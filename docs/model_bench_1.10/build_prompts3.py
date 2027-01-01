import json, os
BASE=os.path.dirname(os.path.abspath(__file__))
data=json.load(open(os.path.join(BASE,'dataset.json')))
SYS_F='''你是评论区分析助手。只依据编号评论原文，不编造评论里没有的事实。直接输出一个JSON对象，不要Markdown、解释或换行。
字段要求：
- summary：24-72字，概括评论区整体评价，兼顾正反两面，不要复述标题。
- sentiment：overall取positive/neutral/negative/mixed（好评和差评都明显时填mixed）。positive、neutral、negative填三类评论的大致条数（整数，按评论条数估计，三者相加约等于总条数），程序会换算成占比。
- topics：必须输出3到4个讨论主题，按热度排序；label为2-8字主题名；summary为10-28字概括该主题下的具体观点；keywords为2-3个评论中出现的原词；evidence为1-2个真实评论编号（如"#3"），必须引用确实谈到该主题的评论。
- highlights：输出3条代表性评论观点，每条不超过28字，使用评论里的说法或简短概括。
- questions：输出1到3条评论中真实出现的提问，每条不超过28字，没有提问才填空数组[]；不要把陈述句改成问句。
- suggestions：输出2条给内容作者或商家的可执行建议，每条不超过32字。
- risk_flags：输出0到2条争议、风险或劝退点，每条不超过24字；没有则空数组[]。'''
def line(c): return f"#{c['id']} [赞{c['likes']}] @{c['author']}：{c['text']}"
def make(scn,qwen3):
    cs=sorted(scn['comments'], key=lambda c:int(c['id']))
    user='来源标题：'+scn['title']+'\n平台：'+scn['platform']+f'\n评论样本（共{len(cs)}条）：\n'+'\n'.join(line(c) for c in cs)
    p=f"<|im_start|>system\n{SYS_F}\n<|im_end|>\n<|im_start|>user\n{user}\n<|im_end|>\n<|im_start|>assistant\n"
    if qwen3: p+='<think>\n\n</think>\n\n'
    return p
man=json.load(open(os.path.join(BASE,'prompts','manifest.json')))
for scn in data:
    for q3 in (False,True):
        suf='qwen3' if q3 else 'qwen25'
        key=f"F_counts_strict__{scn['id']}__{suf}"
        p=make(scn,q3); path=os.path.join(BASE,'prompts',key+'.txt'); open(path,'w').write(p)
        man[key]={'scenario':scn['id'],'variant':'F_counts_strict','format':suf,'max_tokens':640,'grammar':'schema6.gbnf','comments':len(scn['comments']),'path':path,'chars':len(p)}
json.dump(man,open(os.path.join(BASE,'prompts','manifest.json'),'w'),ensure_ascii=False,indent=1)
print('chars',man['F_counts_strict__phone_review__qwen25']['chars'])
