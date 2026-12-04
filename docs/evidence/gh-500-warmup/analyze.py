import re,csv,math,statistics,collections,sys
def parse(path,setname):
    rows=[];runs=[];cur=None
    for line in open(path):
        m=re.match(r'## run (\d+) arm=(\w+) kind=(\w+) index=(\d+)',line)
        if m:
            cur=dict(run=int(m[1]),arm=m[2],kind=m[3],index=int(m[4]),solves={},ov={},notes=0,done=False,cond=[]);runs.append(cur);continue
        if 'MethodSolveBenchmark: ' not in line: continue
        t=line.split('MethodSolveBenchmark: ',1)[1].strip()
        f=dict(x.split('=',1) for x in t.split(',') if '=' in x)
        h=t.split(',')[0]
        if h=='solve': cur['solves'][int(f['ordinal'])]=(int(f['index']),int(f['nanos']),f['outcome'],f['moves'])
        elif h=='overlap': cur['ov'][int(f['ordinal'])]=(f['warmUpRunningAtStart'],f['warmUpRunningAtEnd'],int(f['togetherNanos']))
        elif h.startswith('warmed-up-overlapping') or h=='warmed-up': cur['warm']=int(f['nanos']);cur['warmline']=h
        elif h=='prepared': cur['prep']=int(f['nanos'])
        elif h=='warm-up-note': cur['notes']+=1
        elif h=='conditions': cur['cond'].append(f)
        elif h=='done': cur['done']=True
    return runs
runs=parse(sys.argv[1],sys.argv[2])
ms=lambda n:n/1e6
with open(sys.argv[3],'w',newline='') as o:
    w=csv.writer(o,lineterminator='\n')
    w.writerow('set,arm,kind,run,index,ordinal,millis,outcome,warmup_running_at_start,warmup_running_at_end,together_millis,warmup_millis,prepared_millis'.split(','))
    for r in runs:
        for k in (1,2,3):
            i,n,oc=r['solves'][k][:3];ov=r['ov'].get(k)
            w.writerow([sys.argv[2],r['arm'],r['kind'],r['run'],i,k,f'{ms(n):.3f}',oc,ov[0] if ov else '',ov[1] if ov else '',f'{ms(ov[2]):.3f}' if ov else '',f"{ms(r['warm']):.3f}",f"{ms(r['prep']):.3f}"])
def st(v):
    v=sorted(v);return (len(v),round(statistics.median(v)),round(v[math.ceil(.95*len(v))-1]),round(v[-1]),sum(x>3000 for x in v),sum(x>5000 for x in v),round(v[0]))
print('runs',len(runs),'done',sum(r['done'] for r in runs),'notes',sum(r['notes'] for r in runs),collections.Counter((r['arm'],r['warmline']) for r in runs))
print('outcomes',collections.Counter(s[2].split(',')[0] for r in runs for s in r['solves'].values()))
print('cols n,med,p95,max,>3000,>5000,min')
for kind in ['BEGINNER','TWO_LOOK','FULL_OLL_PLL']:
    for arm in ['join','nojoin']:
        rs=[r for r in runs if r['kind']==kind and r['arm']==arm]
        for k in (1,2,3): print(kind,arm,'solve',k,st([ms(r['solves'][k][1]) for r in rs]))
        print(kind,arm,'warm',st([ms(r['warm']) for r in rs]))
        print(kind,arm,'prep',st([ms(r['prep']) for r in rs]))
        if arm=='nojoin':
            for k in (1,2,3):
                o=[r['ov'][k] for r in rs]
                print(kind,'overlap',k,'startRunning',sum(x[0]=='true' for x in o),'endRunning',sum(x[1]=='true' for x in o),st([ms(x[2]) for x in o]))
            print(kind,'1st frac together',st([100*r['ov'][1][2]/r['solves'][1][1] for r in rs]),'share of warmup',st([100*r['ov'][1][2]/r['warm'] for r in rs]))
            print(kind,'tap-to-result from warmup start',st([ms(r['solves'][1][1]) for r in rs]))
        # paired
    d=[ms(a['solves'][1][1]) for a in runs if a['kind']==kind and a['arm']=='nojoin']
    j=[ms(a['solves'][1][1]) for a in runs if a['kind']==kind and a['arm']=='join']
    pj={r['index']:r for r in runs if r['kind']==kind and r['arm']=='join'}
    diffs=[ms(r['solves'][1][1]-pj[r['index']]['solves'][1][1]) for r in runs if r['kind']==kind and r['arm']=='nojoin']
    tot=[ms(pj[r['index']]['warm']+pj[r['index']]['solves'][1][1]-r['solves'][1][1]) for r in runs if r['kind']==kind and r['arm']=='nojoin']
    mv=all(pj[r['index']]['solves'][k][2:]==r['solves'][k][2:] for r in runs if r['kind']==kind and r['arm']=='nojoin' for k in (1,2,3))
    print(kind,'paired diff nojoin-join 1st',st(diffs),'same outcomes/moves',mv)
