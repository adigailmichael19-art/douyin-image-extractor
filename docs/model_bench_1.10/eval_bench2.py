# -*- coding: utf-8 -*-
"""Round 2：同一批模型原始输出 -> 真实 Java 后处理（LocalOutputPostProcessor）前后对比。
在 eval_bench 指标基础上：
- 对“提示词泄漏标签”（如主题 label 为“3到4个主题”）增加 prompt_leak 标记并扣分；
- 对比 raw / postprocessed 两套结果，统计后处理带来的变化。
"""
import json, os, re, glob, sys
import eval_bench as base

BASE = os.path.dirname(os.path.abspath(__file__))
DATASET = json.load(open(os.path.join(BASE, 'dataset.json'), encoding='utf-8'))
SC = {s['id']: s for s in DATASET}

LEAK_RE = re.compile(r'\d+\s*到\s*\d+\s*个|\d+\s*-\s*\d+\s*个|讨论主题|主题名|主题标签|highlight|suggestion|risk_flags', re.I)

def prompt_leak(obj):
    if not isinstance(obj, dict) or not isinstance(obj.get('topics'), list):
        return False
    for t in obj['topics']:
        if not isinstance(t, dict):
            continue
        label = str(t.get('label', ''))
        if LEAK_RE.search(label):
            return True
    return False

def evaluate(scn, raw_or_obj, elapsed, variant, fmt, model_id):
    obj = raw_or_obj if isinstance(raw_or_obj, dict) else base.load_json_text(raw_or_obj)
    raw_text = json.dumps(obj, ensure_ascii=False) if obj is not None else (raw_or_obj or '')
    res, _ = base.eval_output(scn, raw_text, elapsed, variant, fmt, model_id)
    leak = prompt_leak(obj)
    res['prompt_leak'] = leak
    if leak:
        res['score_raw_formula'] = res['score']
        res['score'] = round(max(0.0, res['score'] - 20.0), 2)
    return res

def load_pp(path):
    d = json.load(open(path, encoding='utf-8'))
    if not d.get('ok') or not isinstance(d.get('processed'), dict):
        return None
    return d['processed']

def main():
    raw_dir = os.path.join(BASE, 'outputs', 'round1_models')
    pp_dir = sys.argv[1] if len(sys.argv) > 1 else '/tmp/pp_out'
    out_path = sys.argv[2] if len(sys.argv) > 2 else os.path.join(BASE, 'results_round2_compare.json')
    model_meta = {
        'qwen25_0.5b_q40': ('Qwen2.5-0.5B-Instruct Q4_0', 352972352),
        'qwen25_0.5b_q4km': ('Qwen2.5-0.5B-Instruct Q4_K_M', 397808192),
        'qwen3_0.6b_q3km': ('Qwen3-0.6B Q3_K_M', 347127488),
        'qwen3_0.6b_q4km': ('Qwen3-0.6B Q4_K_M', 396705472),
        'qwen25_1.5b_q4km': ('Qwen2.5-1.5B-Instruct Q4_K_M', 986048768),
        'qwen3_1.7b_q3km': ('Qwen3-1.7B Q3_K_M', 939539008),
    }
    rows = []
    for f in sorted(glob.glob(os.path.join(raw_dir, '*.txt'))):
        name = os.path.basename(f)[:-4]
        if '__' not in name:
            continue
        mkey, scn = name.rsplit('__', 1)
        if scn not in SC:
            continue
        raw = open(f, encoding='utf-8').read()
        raw_obj = base.load_json_text(raw)
        # Round1 的耗时与旧结果（若有）
        old = None
        old_path = os.path.join(BASE, 'results_round1_models.json')
        if os.path.exists(old_path):
            for r in json.load(open(old_path, encoding='utf-8')):
                if r.get('model') == mkey and r.get('scenario') == scn:
                    old = r
                    break
        elapsed = (old or {}).get('elapsed_s', 0)
        before = evaluate(scn, raw, elapsed, 'F_counts_strict', 'raw-F_counts_strict', mkey)
        pp_path = os.path.join(pp_dir, name + '.json')
        pp_obj = load_pp(pp_path) if os.path.exists(pp_path) else None
        after = evaluate(scn, pp_obj, elapsed, 'F_counts_strict', 'postprocessed', mkey) if pp_obj else None
        model_name, size = model_meta.get(mkey, (mkey, 0))
        rows.append({
            'model': mkey, 'model_name': model_name, 'model_bytes': size,
            'scenario': scn, 'elapsed_s': elapsed,
            'before': before, 'after': after,
            'delta_score': round(after['score'] - before['score'], 2) if after else None,
        })
    payload = {
        'note': '同一批 Round1 输出经 com.douyin.extractor.LocalOutputPostProcessor 真实 Java 后处理后重新评分；耗时为主机 2 核 llama.cpp CLI 数据（含模型加载），非真机数据。',
        'count': len(rows), 'rows': rows,
    }
    json.dump(payload, open(out_path, 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
    print('rows', len(rows))
    keys = ['json_ok','schema_ok','ratio_sum_ok','sent_acc','topic_recall','topic_precision','question_recall','question_precision','evidence_valid','evidence_ground','highlight_ground','score']
    valid = [r for r in rows if r['after']]
    if valid:
        print('n_with_after', len(valid))
        for k in keys:
            b = sum(r['before'][k] for r in valid) / len(valid)
            a = sum(r['after'][k] for r in valid) / len(valid)
            print(f'{k:18s} {b:7.3f} -> {a:7.3f}  ({a-b:+.3f})')

if __name__ == '__main__':
    main()
