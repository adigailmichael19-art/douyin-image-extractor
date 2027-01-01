# -*- coding: utf-8 -*-
import json, collections, os, sys

BASE = os.path.dirname(os.path.abspath(__file__))
rows = json.load(open(os.path.join(BASE, 'results_round2_compare.json'), encoding='utf-8'))['rows']

def agg(rs, side='before'):
    out = {}
    n = len(rs)
    if not n: return out
    for k in ['json_ok','schema_ok','ratio_sum_ok','sent_acc','topic_recall','topic_precision',
              'question_recall','question_precision','evidence_valid','evidence_ground',
              'highlight_ground','score','topics_count','question_count','prompt_leak']:
        vals = []
        for r in rs:
            x = r[side]
            vals.append(float(x.get(k)) if x.get(k) is not None else 0.0)
        out[k] = round(sum(vals)/n, 4)
    out['n'] = n
    out['elapsed_s'] = round(sum(r['elapsed_s'] for r in rs)/n, 1)
    return out

by_model = collections.defaultdict(list)
by_model_scn = collections.defaultdict(list)
for r in rows:
    by_model[r['model']].append(r)
    by_model_scn[(r['model'], r['scenario'])].append(r)

summary = {
    'rows': len(rows),
    'models': {},
    'overall': {'before': agg(rows, 'before'), 'after': agg(rows, 'after')},
    'best_model_by_after_score': None,
}
best = None
for m, rs in sorted(by_model.items()):
    a = agg(rs, 'before'); b = agg(rs, 'after')
    summary['models'][m] = {
        'name': rs[0]['model_name'], 'bytes': rs[0]['model_bytes'], 'n': len(rs),
        'before': a, 'after': b,
        'delta_score': round(b['score'] - a['score'], 2),
        'per_scenario': {r['scenario']: {'before': r['before'], 'after': r['after']} for r in rs},
    }
    if best is None or b['score'] > best[1]:
        best = (m, b['score'])
summary['best_model_by_after_score'] = best[0] if best else None
out = sys.argv[1] if len(sys.argv) > 1 else os.path.join(BASE, 'benchmark_summary_1.10.json')
json.dump(summary, open(out, 'w', encoding='utf-8'), ensure_ascii=False, indent=1)

print('rows', summary['rows'])
print('--- models (before -> after score, elapsed) ---')
for m, v in sorted(summary['models'].items(), key=lambda kv: -kv[1]['after']['score']):
    print(f"{m:18s} n={v['n']} {v['name']:30s} {v['after']['score']:.1f}/{v['before']['score']:.1f} t={v['after']['elapsed_s']:.1f}s "
          f"qrec {v['before']['question_recall']:.2f}->{v['after']['question_recall']:.2f} "
          f"qprec {v['before']['question_precision']:.2f}->{v['after']['question_precision']:.2f} "
          f"evg {v['before']['evidence_ground']:.2f}->{v['after']['evidence_ground']:.2f}")
print('--- overall ---')
for side in ('before','after'):
    o = summary['overall'][side]
    print(side, 'score', o['score'], 'sent', o['sent_acc'], 'qrec', o['question_recall'], 'qprec', o['question_precision'],
          'ev_valid', o['evidence_valid'], 'ev_ground', o['evidence_ground'], 'hl', o['highlight_ground'])
