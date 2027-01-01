import argparse, json, os, subprocess, time, sys
from eval_bench import eval_output, SC
BASE=os.path.dirname(os.path.abspath(__file__))
CLI='/home/user/omni_llm_jni/omni_cli_host'
MODELS={
 'qwen25_0.5b_q40': {'file':'qwen25-q4_0.gguf','fmt':'qwen25','size':352972352},
 'qwen25_0.5b_q4km': {'file':'qwen25-q4km.gguf','fmt':'qwen25','size':397808192},
 'qwen3_0.6b_q3km': {'file':'qwen3-q3km.gguf','fmt':'qwen3','size':347127488},
 'qwen3_0.6b_q4km': {'file':'qwen3-q4km.gguf','fmt':'qwen3','size':396705472},
 'qwen25_1.5b_q4km': {'file':'qwen25-1.5b-q4km.gguf','fmt':'qwen25','size':986048768},
 'qwen3_1.7b_q3km': {'file':'qwen3-1.7b-q3km.gguf','fmt':'qwen3','size':939539008},
}
MAN=json.load(open(os.path.join(BASE,'prompts','manifest.json')))
parser=argparse.ArgumentParser()
parser.add_argument('--tag',required=True)
parser.add_argument('--models',required=True,help='comma list')
parser.add_argument('--variant',required=True)
parser.add_argument('--scenarios',default='all')
parser.add_argument('--grammar',default='')
parser.add_argument('--max-tokens',type=int,default=0)
parser.add_argument('--nctx',type=int,default=2048)
parser.add_argument('--threads',type=int,default=2)
parser.add_argument('--temp',default='')
parser.add_argument('--top-p',default='')
parser.add_argument('--repeat',default='')
parser.add_argument('--seed',default='')
parser.add_argument('--no-grammar',action='store_true')
args=parser.parse_args()
models=args.models.split(',')
scenarios=[s['id'] for s in json.load(open(os.path.join(BASE,'dataset.json')))] if args.scenarios=='all' else args.scenarios.split(',')
outdir=os.path.join(BASE,'outputs',args.tag); os.makedirs(outdir,exist_ok=True)
respath=os.path.join(BASE,f'results_{args.tag}.json')
results=[]
if os.path.exists(respath):
    try: results=json.load(open(respath))
    except Exception: results=[]
done={(r['model'],r['scenario']) for r in results}
env=os.environ.copy()
for k,v in [('OMNI_TEMP',args.temp),('OMNI_TOPP',args.top_p),('OMNI_REPEAT',args.repeat),('OMNI_SEED',args.seed)]:
    if v: env[k]=v
for model in models:
    mi=MODELS[model]
    for scn in scenarios:
        if (model,scn) in done: continue
        fmt=mi['fmt']
        key=f"{args.variant}__{scn}__{fmt}"
        if key not in MAN:
            print('missing prompt',key,flush=True); continue
        man=MAN[key]
        grammar=args.grammar or man['grammar']
        maxtok=args.max_tokens or man['max_tokens']
        gpath=os.path.join(BASE,grammar) if grammar else ''
        cmd=[CLI,os.path.join('/home/user/models/omni',mi['file']),man['path'],str(maxtok),gpath,str(args.nctx),str(args.threads)]
        if args.no_grammar:
            cmd=[CLI,os.path.join('/home/user/models/omni',mi['file']),man['path'],str(maxtok),'',str(args.nctx),str(args.threads)]
        t0=time.time()
        try:
            p=subprocess.run(cmd,capture_output=True,text=True,timeout=420,env=env)
            elapsed=time.time()-t0
            raw=p.stdout
            err=p.stderr.strip()
            rc=p.returncode
        except subprocess.TimeoutExpired:
            elapsed=time.time()-t0; raw=''; err='TIMEOUT'; rc=-9
        outpath=os.path.join(outdir,f'{model}__{scn}.txt')
        open(outpath,'w').write(raw)
        if err: open(os.path.join(outdir,f'{model}__{scn}.err'),'w').write(err)
        r,obj=eval_output(scn,raw,elapsed,args.variant,fmt,model)
        r['rc']=rc; r['stderr']=err[:300]
        results.append(r)
        json.dump(results,open(respath,'w'),ensure_ascii=False,indent=1)
        print(f"[{args.tag}] {model} {scn}: json={int(r['json_ok'])} sent={r['sent_overall']}/{SC[scn]['reference_sentiment']} topics={r['topics_count']} trec={r['topic_recall']:.2f} qrec={r['question_recall']:.2f} qcnt={r['question_count']} evg={r['evidence_ground']:.2f} score={r['score']} t={elapsed:.1f}s rc={rc}",flush=True)
print('DONE',len(results),'results ->',respath,flush=True)
