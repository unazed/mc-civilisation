package dev.concord.sim.forecast;

import dev.concord.sim.econ.Json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A sweep's report: one self-contained HTML page (no network) with the data inline. Targets as a
 * scorecard, a heatmap over the first two axes (any metric and stat, other axes picked) with the
 * lines' crossings drawn as boundaries, a metric along any axis with its p10–p90 band, and the
 * selected point's days. Plain SVG drawn by a little script.
 */
public final class Report {
    private Report() {
    }

    public static String html(Sweep.Result r) {
        Map<String, Object> data = new LinkedHashMap<>();
        Sweep.Spec spec = r.spec();
        data.put("name", spec.name());
        data.put("base", spec.base());
        data.put("days", spec.days());
        data.put("seeds", spec.seeds());
        data.put("runs", r.runs());
        data.put("seconds", Math.round(r.seconds() * 10) / 10.0);
        List<Map<String, Object>> axes = new ArrayList<>();
        for (Sweep.Axis a : spec.axes() == null ? List.<Sweep.Axis>of() : spec.axes()) {
            axes.add(Map.of("name", a.name(), "values", a.values()));
        }
        data.put("axes", axes);
        data.put("metrics", Sweep.METRICS);
        data.put("series", Sweep.SERIES);
        data.put("events", spec.events() == null ? List.of() : spec.events());
        data.put("points", r.points());
        data.put("targets", r.checks());
        data.put("lines", r.balance().lines() == null ? List.of() : r.balance().lines());
        data.put("crossings", r.crossings());
        String json = Json.write(data).replace("</", "<\\/");
        return TEMPLATE.replace("%TITLE%", escape(spec.name())).replace("%DATA%", json);
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static final String TEMPLATE = """
            <!DOCTYPE html>
            <html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
            <title>%TITLE% · balance</title>
            <style>
            :root{--bg:#fcfcfb;--ink:#0b0b0b;--ink2:#52514e;--muted:#898781;--line:#e1e0d9;--axis:#c3c2b7;--card:#f4f3ef;
            --ok-bg:#e9f5e9;--ok:#226b22;--bad-bg:#fbecec;--bad:#a32d2d;--blue:#2a78d6;--orange:#eb6834;--violet:#6250d6}
            @media (prefers-color-scheme:dark){:root{--bg:#151515;--ink:#f0efec;--ink2:#c3c2b7;--muted:#898781;--line:#2c2c2a;
            --axis:#383835;--card:#1f1f1e;--ok-bg:#16301a;--ok:#8fd08f;--bad-bg:#3a1a1a;--bad:#f09595;--blue:#3987e5;--orange:#d95926;--violet:#9085e9}}
            body{margin:0;background:var(--bg);color:var(--ink);font:14px/1.5 system-ui,-apple-system,"Segoe UI",sans-serif}
            main{max-width:1120px;margin:0 auto;padding:20px 24px 48px}
            h1{font-size:20px;font-weight:500;margin:0}h2{font-size:15px;font-weight:500;margin:0 0 8px}
            .sub{color:var(--ink2)}.muted{color:var(--muted);font-size:12px}
            .cards{display:grid;grid-template-columns:repeat(auto-fill,minmax(240px,1fr));gap:8px;margin:16px 0 20px}
            .card{border-radius:8px;padding:10px 12px}.card .v{font-size:20px;font-weight:500}.card .t{font-size:12px}
            .pass{background:var(--ok-bg);color:var(--ok)}.fail{background:var(--bad-bg);color:var(--bad)}
            .row{display:grid;grid-template-columns:minmax(0,1.1fr) minmax(0,1fr);gap:24px;margin-bottom:20px}
            @media (max-width:860px){.row{grid-template-columns:1fr}}
            .controls{display:flex;flex-wrap:wrap;gap:8px;align-items:center;margin-bottom:8px;font-size:13px;color:var(--ink2)}
            select{font:inherit;color:var(--ink);background:var(--card);border:1px solid var(--line);border-radius:6px;padding:3px 6px}
            svg text{font:11px system-ui,sans-serif;fill:var(--muted)}svg .v{fill:var(--ink)}
            .grid4{display:grid;grid-template-columns:repeat(auto-fill,minmax(250px,1fr));gap:16px}
            ul{margin:4px 0;padding-left:18px}li{margin:2px 0}
            .cell{cursor:pointer}
            </style></head><body><main>
            <div id="head"></div><div class="cards" id="cards"></div>
            <div class="row"><section><div class="controls" id="hc"></div><div id="heat"></div></section>
            <section><div class="controls" id="ac"></div><div id="along"></div></section></div>
            <section><h2 id="dt"></h2><div class="grid4" id="days"></div></section>
            <section style="margin-top:20px"><h2>critical points</h2><div id="cross"></div></section>
            </main>
            <script id="data" type="application/json">%DATA%</script>
            <script>
            const D=JSON.parse(document.getElementById('data').textContent,(k,v)=>v==='NaN'?NaN:v==='Infinity'?Infinity:v==='-Infinity'?-Infinity:v);
            const M=Object.fromEntries(D.metrics.map(m=>[m.id,m])),A=D.axes,NS='http://www.w3.org/2000/svg';
            const dark=matchMedia('(prefers-color-scheme: dark)').matches;
            const ramp=['#e6f1fb','#b5d4f4','#85b7eb','#378add','#185fa5','#0c447c'];
            const LC=['--orange','--violet'],LD=['6 3','2 3'];const S={metric:'foodTrend',stat:'median',x:A.length?A[0].name:null,sel:{}};
            if(A.length)A.forEach(a=>S.sel[a.name]=a.values[Math.floor(a.values.length/2)]);
            const css=n=>getComputedStyle(document.documentElement).getPropertyValue(n).trim();
            function el(t,a={},kids=[]){const e=document.createElementNS(NS,t);for(const k in a)e.setAttribute(k,a[k]);kids.forEach(c=>e.append(c));return e}
            function txt(s,a={}){const e=el('text',a);e.textContent=s;return e}
            function h(t,a={},html=''){const e=document.createElement(t);for(const k in a)e.setAttribute(k,a[k]);e.innerHTML=html;return e}
            function fmt(v,m){if(v===undefined||Number.isNaN(v))return '–';if(v===Infinity)return m&&m.id==='recovery'?'not back':'never';
            if(m&&m.unit==='share')return Math.round(v*100)+'%';if(Number.isInteger(v)&&Math.abs(v)<1e6)return String(v);const a=Math.abs(v);return a>=100?v.toFixed(0):a>=10?v.toFixed(1):v.toFixed(2)}
            function stat(p,m,s){const st=p.stats[m];return st?(s==='p50'?st.median:st[s]):NaN}
            function same(p,vals,skip){return A.every(a=>skip.includes(a.name)||Math.abs(p.values[a.name]-vals[a.name])<1e-9)}
            function point(vals){return D.points.find(p=>same(p,vals,[]))}
            function badness(v,m,lo,hi){if(Number.isNaN(v))return null;let t=v===Infinity?1:hi>lo?(v-lo)/(hi-lo):0.5;return M[m].higherBetter?1-t:t}
            function head(){const ax=A.map(a=>a.name+' '+a.values.join('/')).join(' · ');
            document.getElementById('head').innerHTML=`<h1>${D.name}</h1><div class="sub">${ax||'one point'} · ${D.seeds} seeds · ${D.days} days`+
            ` · ${D.runs} runs in ${D.seconds} s</div>`+(D.events.length?`<div class="muted">events: ${D.events.map(e=>'day '+e.day+' '+e.kind+(e.target?' '+e.target:'')).join(', ')}</div>`:'')}
            function cards(){const c=document.getElementById('cards');c.innerHTML='';if(!D.targets.length){c.innerHTML='<div class="muted">no targets</div>';return}
            D.targets.forEach(t=>{const s=t.target.stat||'median',m=s==='share'?{...M[t.target.metric],unit:'share'}:(M[t.target.metric]||{});
            const v=t.low===t.high?fmt(t.low,m):fmt(t.low,m)+'–'+fmt(t.high,m);
            const lim=[t.target.min!=null?'≥ '+fmt(t.target.min,m):'',t.target.max!=null?'≤ '+fmt(t.target.max,m):''].filter(x=>x).join(', ');
            const at=t.target.at?Object.entries(t.target.at).map(([k,v])=>k+' '+v).join(', '):'all points';
            c.append(h('div',{class:'card '+(t.pass?'pass':'fail')},`<div class="t">${t.pass?'✓':'✗'} ${t.target.name}</div><div class="v">${v}</div>`+
            `<div class="t">${s==='share'?'how often':s} ${m.label||t.target.metric} (${lim}) · ${at}</div>`))})}
            function select(id,opts,val,on,label){const s=document.createElement('select');s.id=id;opts.forEach(([v,l])=>{const o=document.createElement('option');o.value=v;o.textContent=l;if(String(v)===String(val))o.selected=true;s.append(o)});
            s.onchange=()=>on(s.value);const w=document.createElement('label');if(label)w.append(label+' ');w.append(s);return w}
            function controls(){const hc=document.getElementById('hc');hc.innerHTML='';
            hc.append(select('m',D.metrics.map(m=>[m.id,m.label]),S.metric,v=>{S.metric=v;draw()}));
            hc.append(select('s',[['median','median'],['p10','p10'],['p90','p90'],['mean','mean'],['share','how often']],S.stat,v=>{S.stat=v;draw()}));
            A.slice(2).forEach(a=>hc.append(select('ax'+a.name,a.values.map(v=>[v,v]),S.sel[a.name],v=>{S.sel[a.name]=+v;draw()},a.name)));
            const ac=document.getElementById('ac');ac.innerHTML='';if(A.length)ac.append(select('x',A.map(a=>[a.name,a.name]),S.x,v=>{S.x=v;draw()},'along'))}
            function heat(){const box=document.getElementById('heat');box.innerHTML='';if(!A.length)return;const xa=A[0],ya=A[1]||{name:'',values:[0]};
            const cw=Math.max(34,Math.min(70,520/xa.values.length)),ch=Math.max(22,Math.min(40,300/ya.values.length)),L=44,T=A[1]?22:8;
            const W=L+cw*xa.values.length+8,H=T+ch*ya.values.length+34;const svg=el('svg',{viewBox:`0 0 ${W} ${H}`,width:'100%',role:'img'});
            const cells=[];xa.values.forEach((x,i)=>ya.values.forEach((y,j)=>{const vals={...S.sel,[xa.name]:x};if(A[1])vals[ya.name]=y;const p=point(vals);if(p)cells.push({i,j,p,v:stat(p,S.metric,S.stat)})}));
            const fin=cells.map(c=>c.v).filter(Number.isFinite),lo=Math.min(...fin),hi=Math.max(...fin);
            cells.forEach(c=>{const b=S.stat==='share'?(M[S.metric].higherBetter?c.v:1-c.v):badness(c.v,S.metric,lo,hi);
            const k=b==null?-1:Math.round(b*(ramp.length-1)),fill=k<0?css('--card'):(dark?ramp[ramp.length-1-k]:ramp[k]);
            const x=L+c.i*cw,y=T+(ya.values.length-1-c.j)*ch;const g=el('g',{class:'cell'});
            g.append(el('rect',{x,y,width:cw-2,height:ch-2,rx:3,fill}));const strong=k>=3;
            g.append(txt(S.stat==='share'?Math.round(c.v*100)+'%':fmt(c.v,M[S.metric]),{x:x+cw/2-1,y:y+ch/2+3,'text-anchor':'middle',style:'fill:'+(k<0?css('--muted'):(strong!==dark?'#fff':'#0b0b0b'))}));
            if(same(c.p,S.sel,[]))g.append(el('rect',{x:x-1,y:y-1,width:cw,height:ch,rx:3,fill:'none',stroke:css('--ink'),'stroke-width':1.5}));
            g.onclick=()=>{S.sel={...c.p.values};draw()};svg.append(g)});
            xa.values.forEach((x,i)=>svg.append(txt(x,{x:L+i*cw+cw/2-1,y:T+ch*ya.values.length+14,'text-anchor':'middle'})));
            if(A[1])ya.values.forEach((y,j)=>svg.append(txt(y,{x:L-6,y:T+(ya.values.length-1-j)*ch+ch/2+3,'text-anchor':'end'})));
            svg.append(txt(xa.name,{x:L+cw*xa.values.length/2,y:H-2,'text-anchor':'middle'}));if(A[1])svg.append(txt(ya.name,{x:L-6,y:12,'text-anchor':'end'}));
            if(A[1])D.lines.forEach((l,li)=>{const col=css(LC[li%2]);let seg=[];const flush=()=>{if(seg.length>1)svg.append(el('polyline',{points:seg.map(p=>p.join(',')).join(' '),
            fill:'none',stroke:col,'stroke-width':2,'stroke-dasharray':LD[li%2]}));seg=[]};xa.values.forEach((x,i)=>{const cs=D.crossings.filter(c=>c.line===li&&c.axis===ya.name&&
            Math.abs(c.others[xa.name]-x)<1e-9&&A.slice(2).every(a=>Math.abs(c.others[a.name]-S.sel[a.name])<1e-9)).sort((a,b)=>a.value-b.value);
            const c=cs[0];if(!c){flush();return}const fy=ya.values.findIndex((v,k)=>k+1<ya.values.length&&c.value>=v&&c.value<=ya.values[k+1]);if(fy<0){flush();return}
            const frac=fy+(c.value-ya.values[fy])/(ya.values[fy+1]-ya.values[fy]);const p=[L+i*cw+cw/2-1,T+(ya.values.length-1-frac)*ch+ch/2-1];seg.push(p);
            svg.append(el('circle',{cx:p[0],cy:p[1],r:3,fill:col}))});flush()});
            box.append(svg);const lg=h('div',{class:'muted'},`${M[S.metric].label} (${S.stat==='share'?'how often':S.stat}) · ${dark?'brighter':'darker'} is worse`+
            (A[1]?D.lines.map((l,i)=>` · <span style="color:var(${LC[i%2]})">${i%2?'···':'- -'} ${l.label}</span>`).join(''):''));box.append(lg)}
            function along(){const box=document.getElementById('along');box.innerHTML='';if(!A.length)return;const xa=A.find(a=>a.name===S.x);
            const ps=xa.values.map(x=>point({...S.sel,[xa.name]:x}));const m=M[S.metric];
            const med=ps.map(p=>p?stat(p,S.metric,'median'):NaN),p10=ps.map(p=>p?stat(p,S.metric,'p10'):NaN),p90=ps.map(p=>p?stat(p,S.metric,'p90'):NaN);
            const lines=D.lines.map((l,i)=>[l,i]).filter(([l])=>l.metric===S.metric);
            const all=[...med,...p10,...p90,...lines.map(([l])=>l.at)].filter(Number.isFinite);if(!all.length){box.append(h('div',{class:'muted'},'no values'));return}
            const inf=[...med,...p10,...p90].some(v=>v===Infinity);let lo=Math.min(...all),hi=Math.max(...all);if(inf){lo=Math.min(lo,0);hi=Math.max(hi,D.days)}
            if(hi===lo){hi+=1;lo-=1}const pad=inf?0:(hi-lo)*0.08;lo-=pad;hi+=pad;
            const W=480,H=250,L=48,R=10,T=6,B=34;const X=i=>L+(xa.values.length<2?0.5:(xa.values[i]-xa.values[0])/(xa.values[xa.values.length-1]-xa.values[0]))*(W-L-R);
            const Y=v=>v===Infinity?T:T+(hi-Math.min(hi,Math.max(lo,v)))/(hi-lo)*(H-T-B);const svg=el('svg',{viewBox:`0 0 ${W} ${H}`,width:'100%',role:'img'});
            for(let k=0;k<=4;k++){const v=lo+(hi-lo)*k/4;svg.append(el('line',{x1:L,x2:W-R,y1:Y(v),y2:Y(v),stroke:css('--line')}));svg.append(txt(fmt(v,m),{x:L-6,y:Y(v)+3,'text-anchor':'end'}))}
            if(inf){svg.append(el('line',{x1:L,x2:W-R,y1:T,y2:T,stroke:css('--axis'),'stroke-dasharray':'2 3'}));svg.append(txt(fmt(Infinity,m),{x:L+4,y:T+11}))}
            let band='';xa.values.forEach((x,i)=>{if(Number.isFinite(p90[i])||p90[i]===Infinity)band+=(band?'L':'M')+X(i)+' '+Y(p90[i])});
            for(let i=xa.values.length-1;i>=0;i--)if(Number.isFinite(p10[i])||p10[i]===Infinity)band+='L'+X(i)+' '+Y(p10[i]);
            if(band)svg.append(el('path',{d:band+'Z',fill:css('--blue'),opacity:0.13}));
            let path='';med.forEach((v,i)=>{if(!Number.isNaN(v))path+=(path?'L':'M')+X(i)+' '+Y(v)});svg.append(el('path',{d:path,fill:'none',stroke:css('--blue'),'stroke-width':2,'stroke-linejoin':'round'}));
            med.forEach((v,i)=>{if(!Number.isNaN(v))svg.append(el('circle',{cx:X(i),cy:Y(v),r:3,fill:css('--blue')}))});
            lines.forEach(([l,li])=>{svg.append(el('line',{x1:L,x2:W-R,y1:Y(l.at),y2:Y(l.at),stroke:css('--axis'),'stroke-dasharray':'3 3'}));
            D.crossings.filter(c=>c.line===li&&c.axis===xa.name&&A.every(a=>a.name===xa.name||Math.abs(c.others[a.name]-S.sel[a.name])<1e-9)).forEach(c=>{
            const i0=xa.values.findIndex((v,k)=>k+1<xa.values.length&&c.value>=v&&c.value<=xa.values[k+1]);if(i0<0)return;
            const x=X(i0)+(X(i0+1)-X(i0))*(c.value-xa.values[i0])/(xa.values[i0+1]-xa.values[i0]);
            svg.append(el('line',{x1:x,x2:x,y1:T,y2:H-B,stroke:css('--orange'),'stroke-width':1.5,'stroke-dasharray':'4 3'}));
            svg.append(txt(l.label+': '+fmt(c.value),{x:x+4,y:T+10,style:'fill:'+css('--orange')}))})});
            xa.values.forEach((x,i)=>svg.append(txt(x,{x:X(i),y:H-B+14,'text-anchor':'middle'})));svg.append(txt(xa.name,{x:(L+W-R)/2,y:H-2,'text-anchor':'middle'}));
            box.append(svg);const others=A.filter(a=>a.name!==xa.name).map(a=>a.name+' '+S.sel[a.name]).join(', ');
            box.append(h('div',{class:'muted'},`${m.label} (${m.unit}): median, band p10–p90${others?' · at '+others:''}`))}
            function days(){const p=point(S.sel);const box=document.getElementById('days');box.innerHTML='';
            document.getElementById('dt').textContent=p?'days at '+(A.map(a=>a.name+' '+p.values[a.name]).join(', ')||'the point'):'';if(!p)return;
            const sf=p.stats.shortfall?p.stats.shortfall.median:NaN;const labels={food:'food in store (servings)',fed:'fed',loyalty:'loyalty',harvests:'harvests'};
            D.series.forEach(k=>{const b=p.daily[k],n=b[1].length,W=260,H=130,L=36,R=6,T=8,B=20;const vals=[...b[0],...b[2]].filter(Number.isFinite);
            let lo=Math.min(0,...vals),hi=Math.max(...vals,k==='fed'?1.2:0);if(hi===lo)hi=lo+1;
            const X=i=>L+(n<2?0:i/(n-1))*(W-L-R),Y=v=>T+(hi-v)/(hi-lo)*(H-T-B);const svg=el('svg',{viewBox:`0 0 ${W} ${H}`,width:'100%',role:'img'});
            [lo,(lo+hi)/2,hi].forEach(v=>{svg.append(el('line',{x1:L,x2:W-R,y1:Y(v),y2:Y(v),stroke:css('--line')}));svg.append(txt(fmt(v),{x:L-4,y:Y(v)+3,'text-anchor':'end'}))});
            let band='';for(let i=0;i<n;i++)if(Number.isFinite(b[2][i]))band+=(band?'L':'M')+X(i)+' '+Y(b[2][i]);for(let i=n-1;i>=0;i--)if(Number.isFinite(b[0][i]))band+='L'+X(i)+' '+Y(b[0][i]);
            if(band)svg.append(el('path',{d:band+'Z',fill:css('--blue'),opacity:0.13}));let path='';b[1].forEach((v,i)=>{if(Number.isFinite(v))path+=(path?'L':'M')+X(i)+' '+Y(v)});
            svg.append(el('path',{d:path,fill:'none',stroke:css('--blue'),'stroke-width':2,'stroke-linejoin':'round'}));
            if(Number.isFinite(sf)&&sf<n){svg.append(el('line',{x1:X(sf),x2:X(sf),y1:T,y2:H-B,stroke:css('--orange'),'stroke-dasharray':'4 3'}));
            svg.append(txt('short',{x:X(sf)+3,y:T+9,style:'fill:'+css('--orange')}))}
            [0,Math.floor((n-1)/2),n-1].forEach((i,k)=>svg.append(txt('day '+i,{x:X(i),y:H-6,'text-anchor':['start','middle','end'][k]})));
            const w=h('div');w.append(h('div',{class:'muted'},labels[k]||k));w.append(svg);box.append(w)})}
            function cross(){const box=document.getElementById('cross');box.innerHTML='';if(!D.lines.length){box.innerHTML='<div class="muted">no lines</div>';return}
            const ul=h('ul');D.lines.forEach((l,li)=>{const parts=A.map(a=>{const cs=D.crossings.filter(c=>c.line===li&&c.axis===a.name&&
            A.every(b=>b.name===a.name||Math.abs(c.others[b.name]-S.sel[b.name])<1e-9));return a.name+' '+(cs.length?cs.map(c=>fmt(c.value)).join(' / '):'not crossed')});
            ul.append(h('li',{},`${l.label} <span class="muted">(${l.stat} ${(M[l.metric]||{}).label||l.metric} = ${fmt(l.at)})</span>: ${parts.join(' · ')}`))});
            box.append(h('div',{class:'muted'},'along each axis from the selected point'));box.append(ul);
            if(D.crossings.length){const all=h('details');all.append(h('summary',{class:'muted'},'every crossing ('+D.crossings.length+')'));const ua=h('ul');
            D.crossings.forEach(c=>{const l=D.lines[c.line];const at=Object.entries(c.others).map(([k,v])=>k+' '+v).join(', ');
            ua.append(h('li',{},`${l.label}: ${c.axis} ${fmt(c.value)}${at?' <span class="muted">at '+at+'</span>':''}`))});all.append(ua);box.append(all)}}
            function draw(){controls();heat();along();days();cross()}
            head();cards();draw();
            </script></body></html>
            """;
}
