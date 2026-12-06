import json,sys
for n in sys.argv[2:]:
    p=f'{sys.argv[1]}/src/p{int(n):03d}.json';d=json.load(open(p,encoding='utf8'));o=[]
    for b in d['blocks']:
        if b['t']=='p' and r'\n\n' in b['text']: o+=[{'t':'p','text':x} for x in b['text'].split(r'\n\n')]
        else: o.append(b)
    d['blocks']=o;json.dump(d,open(p,'w',encoding='utf8'),ensure_ascii=False,indent=1)
