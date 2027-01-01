import json, os, sys
BASE=os.path.dirname(os.path.abspath(__file__))
data=json.load(open(os.path.join(BASE,'dataset.json')))

SCHEMA4=open('/tmp/schema4.gbnf').read()
SCHEMA5=r'''root ::= "{" ws "\"summary\":" ws summary "," ws "\"sentiment\":" ws sentiment "," ws "\"topics\":" ws topics "," ws "\"highlights\":" ws list28 "," ws "\"questions\":" ws list28 "," ws "\"suggestions\":" ws list32 "," ws "\"risk_flags\":" ws list24 "}" ws
sentiment ::= "{" ws "\"overall\":" ws overall "," ws "\"positive\":" ws num "," ws "\"neutral\":" ws num "," ws "\"negative\":" ws num "}" ws
overall ::= "\"positive\"" | "\"neutral\"" | "\"negative\"" | "\"mixed\""
topics ::= "[" ws (topic (ws "," ws topic){0,3})? ws "]"
topic ::= "{" ws "\"label\":" ws label "," ws "\"summary\":" ws topicsum "," ws "\"keywords\":" ws keylist "," ws "\"evidence\":" ws evlist "}" ws
keylist ::= "[" ws (key (ws "," ws key){0,3})? ws "]"
key ::= "\"" char{1,8} "\""
evlist ::= "[" ws (ev (ws "," ws ev){0,1})? ws "]"
ev ::= "\"#" [0-9]{1,2} "\""
list28 ::= "[" ws (s28 (ws "," ws s28){0,2})? ws "]"
s28 ::= "\"" char{2,28} "\""
list32 ::= "[" ws (s32 (ws "," ws s32){0,1})? ws "]"
s32 ::= "\"" char{2,32} "\""
list24 ::= "[" ws (s24 (ws "," ws s24){0,1})? ws "]"
s24 ::= "\"" char{2,24} "\""
summary ::= "\"" char{24,72} "\""
topicsum ::= "\"" char{10,28} "\""
label ::= "\"" char{2,8} "\""
char ::= [^"\\\x7F\x00-\x1F]
num ::= "0" ("." [0-9]{1,3})? | "1" ("." "0"{1,3})?
ws ::= | " " | "\n" [ \t]{0,6}
'''
open(os.path.join(BASE,'schema4.gbnf'),'w').write(SCHEMA4)
open(os.path.join(BASE,'schema5.gbnf'),'w').write(SCHEMA5)

SYS_A=open('/tmp/ptest4_sys.txt').read().split('<|im_end|>')[0].replace('<|im_start|>system\n','').strip()

SYS_B='''你是评论区分析助手。只依据编号评论原文，不编造评论里没有的事实。直接输出一个JSON对象，不要Markdown、解释或换行。
字段要求：
- summary：24-70字，概括评论区对来源内容的整体评价，保留正反两面。
- sentiment：overall取positive/neutral/negative/mixed；positive、neutral、negative是三类评论占比（0到1的小数，三项相加约等于1），按评论条数估计，不要按点赞数。
- topics：列出1-4个讨论主题；label为2-8字主题名，summary为10-28字概括该主题下的观点，keywords为2-4个评论中出现的原词，evidence填1-2个真实评论编号如"#3"。
- highlights：最多3条代表性观点，每条不超过28字，尽量使用评论里的说法。
- questions：最多3条评论中真实出现的提问，没有则空数组；不要把观点改成问句。
- suggestions：最多2条给内容作者或商家的建议，每条不超过32字。
- risk_flags：最多2条需要注意的风险或争议点，没有则空数组。'''

SYS_C=SYS_B+'''
示例（仅示意格式，不要复用示例内容）：
样本：#1 很省电但有点重。#2 请问有快充吗？#3 价格太贵。
正确输出：{"summary":"评论认为产品省电但偏重，价格偏贵，并关心是否有快充。","sentiment":{"overall":"mixed","positive":0.333,"neutral":0.333,"negative":0.334},"topics":[{"label":"续航与重量","summary":"认可省电，但觉得机身偏重","keywords":["省电","重"],"evidence":["#1"]},{"label":"价格","summary":"认为售价偏贵","keywords":["价格","贵"],"evidence":["#3"]},{"label":"快充","summary":"用户询问是否支持快充","keywords":["快充"],"evidence":["#2"]}],"highlights":["省电但机身偏重","价格太贵"],"questions":["请问有快充吗？"],"suggestions":["说明快充规格"],"risk_flags":["价格偏高"]}'''

def comment_line(c):
    return f"#{c['id']} [赞{c['likes']}] @{c['author']}：{c['text']}"

def make_prompt(scn, sys_text, max_comments, qwen3):
    cs=sorted(scn['comments'], key=lambda c:(-c['likes'], int(c['id'])))[:max_comments]
    # keep display order by original id for readability
    cs=sorted(cs, key=lambda c:int(c['id']))
    user='来源标题：' + scn['title'] + '\n平台：' + scn['platform'] + f'\n评论样本（共{len(cs)}条）：\n' + '\n'.join(comment_line(c) for c in cs)
    p=f"<|im_start|>system\n{sys_text}\n<|im_end|>\n<|im_start|>user\n{user}\n<|im_end|>\n<|im_start|>assistant\n"
    if qwen3:
        p += "<think>\n\n</think>\n\n"
    return p, len(cs)

variants={
    'A_base15': (SYS_A, 15, 'schema4.gbnf', 420),
    'B_v2full24': (SYS_B, 24, 'schema5.gbnf', 560),
    'C_fewshot24': (SYS_C, 24, 'schema5.gbnf', 560),
}
os.makedirs(os.path.join(BASE,'prompts'), exist_ok=True)
manifest={}
for scn in data:
    for v,(sys_text,mc,schema,maxtok) in variants.items():
        for qwen3 in (False,True):
            suffix='qwen3' if qwen3 else 'qwen25'
            p,n=make_prompt(scn,sys_text,mc,qwen3)
            key=f"{v}__{scn['id']}__{suffix}"
            path=os.path.join(BASE,'prompts',key+'.txt')
            open(path,'w').write(p)
            manifest[key]={'scenario':scn['id'],'variant':v,'format':suffix,'max_tokens':maxtok,'grammar':schema,'comments':n,'path':path,'chars':len(p)}
json.dump(manifest,open(os.path.join(BASE,'prompts','manifest.json'),'w'),ensure_ascii=False,indent=1)
print('wrote',len(manifest),'prompts')
for k in ['A_base15__phone_review__qwen25','B_v2full24__phone_review__qwen25','C_fewshot24__phone_review__qwen25']:
    print(k, manifest[k]['chars'])
