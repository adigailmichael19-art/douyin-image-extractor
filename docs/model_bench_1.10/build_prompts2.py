import json, os
BASE=os.path.dirname(os.path.abspath(__file__))
data=json.load(open(os.path.join(BASE,'dataset.json')))
SYS_D='''你是评论区分析助手。只依据编号评论原文，不编造评论里没有的事实。直接输出一个JSON对象，不要Markdown、解释或换行。
必须输出以下7个字段：
- summary：40-70字，概括评论区对来源内容的整体评价，兼顾正反两面，不要只复述标题。
- sentiment：overall取positive/neutral/negative/mixed；若好评和差评都明显则填mixed。positive、neutral、negative是三类评论的条数占比（0到1的小数，三项相加必须为1.000），按评论条数估计，不要按点赞数。
- topics：必须列出3到4个最受关注的讨论主题，按热度排序。每个主题含label（2-8字主题名）、summary（12-28字，概括该主题下的具体观点）、keywords（2-4个评论中出现的原词）、evidence（1-2个真实评论编号，如"#3"；必须引用确实谈到该主题的评论）。
- highlights：必须输出3条代表性评论观点，每条不超过28字，使用评论里的说法或简短概括。
- questions：列出评论中真实出现的提问，最多3条，每条不超过28字；只要评论里有疑问句就至少列出1条，没有提问才填[]；不要把陈述句改成问句。
- suggestions：必须输出2条给内容作者或商家的可执行建议，每条不超过32字。
- risk_flags：输出1-2条争议、风险或劝退点，每条不超过24字；没有才填[]。'''
SYS_E=SYS_D+'''
格式示意（内容仅作示例，不要照抄）：
{"summary":"评论认为产品省电且拍照不错，但价格偏贵、充电偏慢，适合看重续航的用户。","sentiment":{"overall":"mixed","positive":0.5,"neutral":0.2,"negative":0.3},"topics":[{"label":"续航","summary":"多数用户认可电池耐用，轻度使用一天一充","keywords":["省电","电池"],"evidence":["#1","#3"]},{"label":"价格","summary":"不少人认为定价偏高，促销时更值得买","keywords":["价格","贵"],"evidence":["#2"]},{"label":"充电","summary":"用户反映充电速度慢，希望提升功率","keywords":["充电","慢"],"evidence":["#4"]}],"highlights":["电池耐用一天一充","价格偏高","充电速度偏慢"],"questions":["支持多少瓦快充？","什么时候降价？"],"suggestions":["说明快充规格","关注促销节点"],"risk_flags":["定价偏高"]}'''
def line(c): return f"#{c['id']} [赞{c['likes']}] @{c['author']}：{c['text']}"
def make(scn, sys_text, qwen3):
    cs=sorted(scn['comments'], key=lambda c:int(c['id']))
    user='来源标题：' + scn['title'] + '\n平台：' + scn['platform'] + f'\n评论样本（共{len(cs)}条）：\n' + '\n'.join(line(c) for c in cs)
    p=f"<|im_start|>system\n{sys_text}\n<|im_end|>\n<|im_start|>user\n{user}\n<|im_end|>\n<|im_start|>assistant\n"
    if qwen3: p += "<think>\n\n</think>\n\n"
    return p
man=json.load(open(os.path.join(BASE,'prompts','manifest.json')))
for v,sys_text in [('D_counts',SYS_D),('E_counts_ex',SYS_E)]:
    for scn in data:
        for q3 in (False,True):
            suf='qwen3' if q3 else 'qwen25'
            key=f"{v}__{scn['id']}__{suf}"
            p=make(scn,sys_text,q3)
            path=os.path.join(BASE,'prompts',key+'.txt')
            open(path,'w').write(p)
            man[key]={'scenario':scn['id'],'variant':v,'format':suf,'max_tokens':560,'grammar':'schema5.gbnf','comments':len(scn['comments']),'path':path,'chars':len(p)}
json.dump(man,open(os.path.join(BASE,'prompts','manifest.json'),'w'),ensure_ascii=False,indent=1)
print('total',len(man),'D chars',man['D_counts__phone_review__qwen25']['chars'],'E chars',man['E_counts_ex__phone_review__qwen25']['chars'])
