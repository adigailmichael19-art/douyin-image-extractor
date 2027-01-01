#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""6.0 下载管理器性能基准：串行流式无重试 vs 并发 Range + 失败重试 + 断点续传。

使用仓库自带的本地 MockPlatformServer，结果可复现；只代表本地回环链路的
相对差异，不等同于真实平台 CDN 的绝对速度。输出 JSON 与 Markdown 表格。
"""

from __future__ import annotations

import argparse
import json
import platform
import sys
import tempfile
import time
import tracemalloc
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
sys.path.insert(0, str(ROOT / "tests"))

from media_core.network import HttpClient, download_file  # noqa: E402
from mock_media_server import MockPlatformServer  # noqa: E402

FILES = 10
FILE_SIZE = 128 * 1024
CHUNK_SIZE = 16 * 1024
CHUNK_DELAY = 0.010
FAILED_PATH = "/files/f03.bin"
RESUME_SIZE = 512 * 1024


def blob(size: int, seed: int = 1) -> bytes:
    pattern = bytes((i * 31 + seed) % 251 for i in range(257))
    return (pattern * (size // len(pattern) + 1))[:size]


def make_server(with_failure: bool) -> MockPlatformServer:
    server = MockPlatformServer(chunk_delay=CHUNK_DELAY, chunk_size=CHUNK_SIZE)
    for index in range(FILES):
        server.add_file(f"/files/f{index:02d}.bin", blob(FILE_SIZE, index + 1))
    if with_failure:
        server.failures[FAILED_PATH] = 1
    return server


def run_batch_baseline(root: Path) -> dict:
    server = make_server(with_failure=True)
    client = HttpClient()
    ok = 0
    failed = 0
    errors = []
    bytes_ok = 0
    tracemalloc.start()
    cpu_start = time.process_time()
    start = time.perf_counter()
    try:
        for index in range(FILES):
            dest = root / f"baseline_{index:02d}.bin"
            try:
                result = download_file(
                    client, [f"{server.base_url}/files/f{index:02d}.bin"], dest,
                    force_stream=True, retries=0, probe_timeout=5.0)
                ok += 1
                bytes_ok += result.bytes
            except Exception as exc:  # noqa: BLE001
                failed += 1
                errors.append(f"f{index:02d}: {type(exc).__name__}: {exc}")
        elapsed = time.perf_counter() - start
        cpu = time.process_time() - cpu_start
        peak_memory = tracemalloc.get_traced_memory()[1]
    finally:
        tracemalloc.stop()
        client.close()
        server_bytes = sum(server.bytes_served.values())
        max_active = server.max_active_requests
        server.close()
    total = ok + failed
    return {
        "label": "优化前：串行 + 流式 + 无重试",
        "files_total": total,
        "files_ok": ok,
        "files_failed": failed,
        "failure_rate": round(failed / total, 4) if total else 0.0,
        "elapsed_ms": round(elapsed * 1000, 1),
        "throughput_mb_s": round((bytes_ok / (1024 * 1024)) / elapsed, 2) if elapsed else 0.0,
        "bytes_success": bytes_ok,
        "bytes_served_by_server": server_bytes,
        "peak_memory_kb": round(peak_memory / 1024, 1),
        "cpu_time_ms": round(cpu * 1000, 1),
        "max_concurrent_requests": max_active,
        "errors": errors,
    }


def run_batch_optimized(root: Path) -> dict:
    server = make_server(with_failure=True)
    client = HttpClient()
    tracemalloc.start()
    cpu_start = time.process_time()
    start = time.perf_counter()
    futures = []

    def one(index: int, client: HttpClient) -> tuple[bool, int, str]:
        dest = root / f"optimized_{index:02d}.bin"
        try:
            result = download_file(
                client, [f"{server.base_url}/files/f{index:02d}.bin"], dest,
                retries=2, chunk_size=512 * 1024, probe_timeout=5.0)
            return True, result.bytes, ""
        except Exception as exc:  # noqa: BLE001
            return False, 0, f"f{index:02d}: {type(exc).__name__}: {exc}"

    # Each worker gets its own HttpClient (requests.Session) for real parallelism.
    clients = [HttpClient() for _ in range(4)]
    try:
        with ThreadPoolExecutor(max_workers=4) as pool:
            for index in range(FILES):
                futures.append(pool.submit(one, index, clients[index % 4]))
            results = [future.result() for future in futures]
        elapsed = time.perf_counter() - start
        cpu = time.process_time() - cpu_start
        peak_memory = tracemalloc.get_traced_memory()[1]
    finally:
        tracemalloc.stop()
        for item in clients:
            item.close()
        server_bytes = sum(server.bytes_served.values())
        max_active = server.max_active_requests
        server.close()
    ok = sum(1 for success, _, _ in results if success)
    failed = len(results) - ok
    errors = [error for _, _, error in results if error]
    bytes_ok = sum(size for success, size, _ in results if success)
    total = len(results)
    return {
        "label": "优化后：并发 4 + Range 分块 + 失败重试",
        "files_total": total,
        "files_ok": ok,
        "files_failed": failed,
        "failure_rate": round(failed / total, 4) if total else 0.0,
        "elapsed_ms": round(elapsed * 1000, 1),
        "throughput_mb_s": round((bytes_ok / (1024 * 1024)) / elapsed, 2) if elapsed else 0.0,
        "bytes_success": bytes_ok,
        "bytes_served_by_server": server_bytes,
        "peak_memory_kb": round(peak_memory / 1024, 1),
        "cpu_time_ms": round(cpu * 1000, 1),
        "max_concurrent_requests": max_active,
        "errors": errors,
    }


def run_resume_baseline(root: Path) -> dict:
    server = MockPlatformServer(chunk_delay=CHUNK_DELAY, chunk_size=CHUNK_SIZE)
    data = blob(RESUME_SIZE, 42)
    server.add_file("/resume.bin", data)
    dest = root / "resume_baseline.bin"
    part = root / "resume_baseline.bin.part"
    part.write_bytes(data[: RESUME_SIZE // 2])  # 中断遗留的 .part
    client = HttpClient()
    tracemalloc.start()
    cpu_start = time.process_time()
    start = time.perf_counter()
    try:
        result = download_file(
            client, [f"{server.base_url}/resume.bin"], dest,
            force_stream=True, retries=0, probe_timeout=5.0)
        elapsed = time.perf_counter() - start
        cpu = time.process_time() - cpu_start
        peak_memory = tracemalloc.get_traced_memory()[1]
    finally:
        tracemalloc.stop()
        client.close()
        served = sum(server.bytes_served.values())
        server.close()
    return {
        "label": "优化前：忽略 .part 从头流式下载",
        "file_size_bytes": RESUME_SIZE,
        "elapsed_ms": round(elapsed * 1000, 1),
        "bytes_served_by_server": served,
        "resumed_from_bytes": result.resumed_from,
        "range_supported": result.range_supported,
        "peak_memory_kb": round(peak_memory / 1024, 1),
        "cpu_time_ms": round(cpu * 1000, 1),
    }


def run_resume_optimized(root: Path) -> dict:
    server = MockPlatformServer(chunk_delay=CHUNK_DELAY, chunk_size=CHUNK_SIZE)
    data = blob(RESUME_SIZE, 42)
    server.add_file("/resume.bin", data)
    dest = root / "resume_optimized.bin"
    part = root / "resume_optimized.bin.part"
    part.write_bytes(data[: RESUME_SIZE // 2])  # 中断遗留的 .part
    client = HttpClient()
    tracemalloc.start()
    cpu_start = time.process_time()
    start = time.perf_counter()
    try:
        result = download_file(
            client, [f"{server.base_url}/resume.bin"], dest,
            retries=2, chunk_size=512 * 1024, probe_timeout=5.0)
        elapsed = time.perf_counter() - start
        cpu = time.process_time() - cpu_start
        peak_memory = tracemalloc.get_traced_memory()[1]
    finally:
        tracemalloc.stop()
        client.close()
        served = sum(server.bytes_served.values())
        server.close()
    return {
        "label": "优化后：探测 Range 并从 .part 断点续传",
        "file_size_bytes": RESUME_SIZE,
        "elapsed_ms": round(elapsed * 1000, 1),
        "bytes_served_by_server": served,
        "resumed_from_bytes": result.resumed_from,
        "range_supported": result.range_supported,
        "peak_memory_kb": round(peak_memory / 1024, 1),
        "cpu_time_ms": round(cpu * 1000, 1),
    }


def markdown_table(report: dict) -> str:
    lines = []
    lines.append("| 场景 | 版本 | 耗时 (ms) | 吞吐 (MB/s) | 失败率 | 峰值内存 (KB) | CPU (ms) | 服务端发送字节 | 最大并发连接 |")
    lines.append("|---|---|---:|---:|---:|---:|---:|---:|---:|")
    for key in ("scenario_batch", "scenario_resume"):
        data = report[key]
        for side in ("baseline", "optimized"):
            row = data[side]
            throughput = row.get("throughput_mb_s", "—")
            failure = row.get("failure_rate", "—")
            if isinstance(failure, float):
                failure = f"{failure * 100:.1f}%"
            lines.append(
                f"| {key} | {row['label']} | {row['elapsed_ms']} | {throughput} | "
                f"{failure} | {row['peak_memory_kb']} | {row['cpu_time_ms']} | "
                f"{row['bytes_served_by_server']} | "
                f"{row.get('max_concurrent_requests', '—')} |")
    return "\n".join(lines) + "\n"


def main() -> int:
    parser = argparse.ArgumentParser(description="OmniMedia 6.0 下载性能基准")
    parser.add_argument("--json-out", default="")
    parser.add_argument("--markdown-out", default="")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory(prefix="omni-bench-") as tmp:
        root = Path(tmp)
        report = {
            "generated_at": time.strftime("%Y-%m-%d %H:%M:%S %z"),
            "environment": {
                "python": platform.python_version(),
                "platform": platform.platform(),
                "scenario_batch": {
                    "files": FILES,
                    "file_size_bytes": FILE_SIZE,
                    "chunk_size_bytes": CHUNK_SIZE,
                    "chunk_delay_ms": CHUNK_DELAY * 1000,
                    "transient_failure_injected": FAILED_PATH,
                    "optimized_concurrency": 4,
                },
                "scenario_resume": {
                    "file_size_bytes": RESUME_SIZE,
                    "existing_part_bytes": RESUME_SIZE // 2,
                    "chunk_delay_ms": CHUNK_DELAY * 1000,
                },
            },
            "scenario_batch": {
                "baseline": run_batch_baseline(root),
                "optimized": run_batch_optimized(root),
            },
            "scenario_resume": {
                "baseline": run_resume_baseline(root),
                "optimized": run_resume_optimized(root),
            },
        }
    base = report["scenario_batch"]["baseline"]
    opt = report["scenario_batch"]["optimized"]
    base_r = report["scenario_resume"]["baseline"]
    opt_r = report["scenario_resume"]["optimized"]
    summary = {
        "batch_speedup": round(base["elapsed_ms"] / max(1.0, opt["elapsed_ms"]), 2),
        "batch_failure_rate_before": base["failure_rate"],
        "batch_failure_rate_after": opt["failure_rate"],
        "resume_elapsed_saved_percent": round(
            (1 - opt_r["elapsed_ms"] / max(1.0, base_r["elapsed_ms"])) * 100, 1),
        "resume_bytes_saved_percent": round(
            (1 - opt_r["bytes_served_by_server"] /
             max(1, base_r["bytes_served_by_server"])) * 100, 1),
    }
    report["summary"] = summary
    table = markdown_table(report)
    print(table)
    print(json.dumps(report, ensure_ascii=False, indent=2))
    if args.json_out:
        Path(args.json_out).write_text(
            json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    if args.markdown_out:
        Path(args.markdown_out).write_text(table, encoding="utf-8")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
