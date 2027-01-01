import json, os, re, math

BASE=os.path.dirname(os.path.abspath(__file__))
DATA=json.load(open(os.path.join(BASE,'dataset.json')))
SC={s['id']:s for s in DATA}

def load_json_text(text):
    if not text: return None
    t=text.strip()
    # strip code fences if any
    t=re.sub(r'^```(?:json)?\s*','',t)
    t=re.sub(r'\s*```$','',t)
    a=t.find('{'); b=t.rfind('}')
    if a<0 or b<=a: return None
    try:
        obj=json.loads(t[a:b+1])
        return obj if isinstance(obj,dict) else None
    except Exception:
        return None

def as_float(x):
    try: return float(x)
    except Exception: return None

def schema_info(obj):
    req=['summary','sentiment','topics','highlights','questions','suggestions','risk_flags']
    info={'has_all_keys':False,'struct_ok':False,'overall_valid':False,'ratio_sum':None,'ratio_sum_ok':False,'topics_count':0,'question_count':0,'issues':[]}
    if not isinstance(obj,dict): return info
    info['has_all_keys']=all(k in obj for k in req)
    issues=[]
    if not isinstance(obj.get('summary'),str) or not obj.get('summary','').strip(): issues.append('summary')
    s=obj.get('sentiment')
    if isinstance(s,dict):
        ov=s.get('overall')
        info['overall_valid']=ov in ('positive','neutral','negative','mixed')
        vals=[as_float(s.get(k)) for k in ('positive','neutral','negative')]
        if all(v is not None for v in vals):
            tot=sum(vals)
            if tot>0 and all(v>=0 for v in vals):
                info['ratio_sum']=sum(v/tot for v in vals)
                info['ratio_sum_ok']=True
                info['ratio_values']=[round(v/tot,4) for v in vals]
            else:
                info['ratio_sum']=tot
                info['ratio_sum_ok']=False
        else: issues.append('ratios')
    else: issues.append('sentiment')
    for k in ('highlights','questions','suggestions','risk_flags'):
        if not isinstance(obj.get(k),list) or not all(isinstance(x,str) for x in obj.get(k)):
            issues.append(k)
    t=obj.get('topics')
    if isinstance(t,list):
        info['topics_count']=len(t)
        if len(t)>4: issues.append('topics>4')
        for i,x in enumerate(t):
            if not isinstance(x,dict): issues.append(f'topic{i}'); continue
            for fk in ('label','summary','keywords','evidence'):
                if fk not in x: issues.append(f'topic{i}.{fk}')
            if not isinstance(x.get('keywords'),list): issues.append(f'topic{i}.keywords')
            if not isinstance(x.get('evidence'),list): issues.append(f'topic{i}.evidence')
    else: issues.append('topics')
    info['issues']=issues
    info['struct_ok']=not issues
    return info

def contains_any(text, kws):
    low=text.lower()
    return any(str(k).lower() in low for k in kws)

def eval_output(scn, raw, elapsed, variant, format_name, model_id):
    obj=load_json_text(raw)
    sc=SC[scn]
    # included comment ids (A baseline picks top 15 by likes)
    if variant=='A_base15':
        included={str(c['id']) for c in sorted(sc['comments'], key=lambda c:(-c['likes'], int(c['id'])))[:15]}
    else:
        included={str(c['id']) for c in sc['comments']}
    comments_by_id={str(c['id']):c for c in sc['comments']}
    res={
        'model':model_id,'scenario':scn,'variant':variant,'format':format_name,
        'elapsed_s':round(elapsed,2),'output_chars':len(raw or ''),'json_ok':obj is not None,
    }
    si=schema_info(obj)
    res['schema']=si
    res['parse_ratio']=1.0 if obj else 0.0
    res['schema_ok']=1.0 if (obj and si['struct_ok'] and si['overall_valid']) else 0.0
    res['ratio_sum_ok']=1.0 if si['ratio_sum_ok'] else 0.0
    res['sent_acc']=1.0 if (obj and isinstance(obj.get('sentiment'),dict) and obj['sentiment'].get('overall')==sc['reference_sentiment']) else 0.0
    res['sent_overall']=obj.get('sentiment',{}).get('overall') if isinstance(obj,dict) and isinstance(obj.get('sentiment'),dict) else None
    res['ratio_sum']=si['ratio_sum']
    if not obj:
        res.update({'topic_recall':0,'topic_precision':0,'question_recall':0,'question_precision':0,'evidence_valid':0,'evidence_ground':0,'highlight_ground':0,'topics_count':0,'score':0,'valid_question_count':0})
        return res,obj
    topics=obj.get('topics') if isinstance(obj.get('topics'),list) else []
    qs=obj.get('questions') if isinstance(obj.get('questions'),list) else []
    # topic recall across ref groups
    ref_topics=sc['topics']
    model_topic_texts=[]
    for t in topics:
        if not isinstance(t,dict): continue
        kws=t.get('keywords') if isinstance(t.get('keywords'),list) else []
        model_topic_texts.append(str(t.get('label',''))+' '+str(t.get('summary',''))+' '+' '.join(str(k) for k in kws))
    hit_refs=0
    for g in ref_topics:
        if any(contains_any(tx,g) for tx in model_topic_texts): hit_refs+=1
    res['topic_recall']=hit_refs/len(ref_topics) if ref_topics else 0
    res['topic_quality']=hit_refs
    # topic precision
    tp=0
    for tx in model_topic_texts:
        if any(contains_any(tx,g) for g in ref_topics): tp+=1
    res['topic_precision']=tp/len(model_topic_texts) if model_topic_texts else 0
    res['topics_count']=len(model_topic_texts)
    # questions
    qtexts=[str(q) for q in qs]
    qhit=sum(1 for g in sc['questions'] if any(contains_any(q,g) for q in qtexts))
    res['question_recall']=qhit/len(sc['questions']) if sc['questions'] else 0
    vq=sum(1 for q in qtexts if any(contains_any(q,g) for g in sc['questions']))
    res['valid_question_count']=vq
    res['question_count']=len(qtexts)
    res['question_precision']=vq/len(qtexts) if qtexts else 0
    # evidence
    ev_total=0; ev_valid=0; ev_ground=0
    for t in topics:
        if not isinstance(t,dict): continue
        evs=t.get('evidence') if isinstance(t.get('evidence'),list) else []
        label=str(t.get('label',''))
        kws=[str(k) for k in (t.get('keywords') if isinstance(t.get('keywords'),list) else [])]
        # match ref group for this topic
        matched_ref=None
        for g in ref_topics:
            if contains_any(label+' '+str(t.get('summary',''))+' '+' '.join(kws), g):
                matched_ref=g; break
        for e in evs:
            m=re.search(r'#\s*(\d{1,3})', str(e))
            cid=m.group(1) if m else str(e).lstrip('#')
            ev_total+=1
            if cid in included:
                ev_valid+=1
                c=comments_by_id.get(cid)
                if c:
                    ctext=c['text']
                    direct_hit=(any(k and k in ctext for k in kws))
                    label_hit=any(ch in ctext for ch in label if '\u4e00'<=ch<='\u9fff' and len(label)<=8) and len(label)>=2
                    # require 2-char overlap from label or ref keywords
                    ref_hit=False
                    if matched_ref:
                        ref_hit=any(str(gk).lower() in ctext.lower() for gk in matched_ref)
                    bigrams=[label[i:i+2] for i in range(max(0,len(label)-1))]
                    label_hit=any(bg in ctext for bg in bigrams) or (label[:2] in ctext if len(label)>=2 else False)
                    if direct_hit or ref_hit or label_hit:
                        ev_ground+=1
    res['evidence_valid']=ev_valid/ev_total if ev_total else 0
    res['evidence_ground']=ev_ground/ev_total if ev_total else 0
    res['evidence_total']=ev_total
    # highlights grounding
    hl=obj.get('highlights') if isinstance(obj.get('highlights'),list) else []
    hg=0
    for h in hl:
        h=str(h)
        if len(h)>=3 and any(h in c['text'] for c in sc['comments']):
            hg+=1; continue
        grams={h[i:i+2] for i in range(len(h)-1) if '\u4e00'<=h[i]<='\u9fff' and '\u4e00'<=h[i+1]<='\u9fff'}
        if not grams: grams={h[i:i+2] for i in range(len(h)-1)} if len(h)>=2 else set()
        best=0
        for c in sc['comments']:
            ct=c['text']
            if grams:
                best=max(best, sum(1 for g in grams if g in ct)/len(grams))
        if best>=0.3: hg+=1
    res['highlight_ground']=hg/len(hl) if hl else 0
    res['highlights_count']=len(hl)
    # composite score 0-100
    score=100*(0.10*res['json_ok']+0.08*res['schema_ok']+0.06*res['ratio_sum_ok']+0.10*res['sent_acc']
               +0.22*res['topic_recall']+0.08*res['topic_precision']
               +0.16*res['question_recall']+0.05*res['question_precision']
               +0.07*res['evidence_ground']+0.05*res['evidence_valid']+0.03*res['highlight_ground'])
    # small penalty for too few topics/questions
    if res['topics_count']<3: score-=3
    if res['question_count']==0: score-=4
    res['score']=round(max(0,score),2)
    return res,obj
