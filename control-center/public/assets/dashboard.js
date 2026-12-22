(function(root){
  'use strict';
  const colors=['#72e6bf','#88bcff','#b7a5f9','#f0c47b'];
  function svg(tag,attributes={},text){const node=document.createElementNS('http://www.w3.org/2000/svg',tag);for(const[k,v]of Object.entries(attributes))node.setAttribute(k,String(v));if(text!==undefined)node.textContent=text;return node;}
  function legend(entries){const row=el('div',null,'chart-legend');for(const[label,color]of entries){const item=el('span'),dot=el('i');dot.style.background=color;item.append(dot,document.createTextNode(label));row.append(item);}return row;}
  function card(label,value,note,glyph,tone,tag,hash){const box=el('a',null,'metric-card '+tone);box.href='#'+hash;const top=el('div',null,'metric-top'),symbol=el('span',null,'metric-symbol');symbol.append(icon(glyph));top.append(el('span',label,'metric-label'),symbol);box.append(top,el('strong',String(value)),el('small',note));return box;}
  function activityChart(days){
    const box=panel('Device Activity');box.classList.add('chart-panel','activity-chart');box.append(el('span','7 days · UTC','chart-period'));
    const chart=svg('svg',{viewBox:'0 0 620 250',role:'img','aria-label':'Latest device contact and enrollments by UTC day. Exact values are in the table below.'});
    const defs=svg('defs'),gradient=svg('linearGradient',{id:'contact-area',x1:0,y1:0,x2:0,y2:1});gradient.append(svg('stop',{offset:0,'stop-color':colors[0],'stop-opacity':'.28'}),svg('stop',{offset:1,'stop-color':colors[0],'stop-opacity':0}));defs.append(gradient);chart.append(defs);
    const max=Math.max(4,...days.flatMap(d=>[d.latest_contact,d.enrolled])),ceiling=Math.ceil(max/4)*4,x=i=>48+i*90,y=n=>204-n/ceiling*168;
    for(let i=0;i<5;i++){const value=i*ceiling/4;chart.append(svg('line',{x1:40,x2:606,y1:y(value),y2:y(value),class:'chart-gridline'}),svg('text',{x:30,y:y(value)+4,'text-anchor':'end'},String(value)));}
    const points=days.map((d,i)=>[x(i),y(d.latest_contact)]),path=points.map(([px,py],i)=>(i?'L':'M')+px+' '+py).join(' ');
    if(points.length)chart.append(svg('path',{d:path+' L'+x(points.length-1)+' 204 L48 204Z',fill:'url(#contact-area)'}));
    days.forEach((d,i)=>{const bar=svg('rect',{x:x(i)-12,y:y(d.enrolled),width:24,height:204-y(d.enrolled),rx:2,fill:'#35b59a'});bar.append(svg('title',{},d.day+': '+d.enrolled+' enrolled'));chart.append(bar,svg('text',{x:x(i),y:229,'text-anchor':'middle'},new Date(d.day+'T00:00:00Z').toLocaleDateString(undefined,{weekday:'short',timeZone:'UTC'})));});
    chart.append(svg('path',{d:path,fill:'none',stroke:colors[0],'stroke-width':2}));points.forEach(([px,py],i)=>{const point=svg('circle',{cx:px,cy:py,r:3,fill:'#f28aff'});point.append(svg('title',{},days[i].day+': '+days[i].latest_contact+' latest contacts'));chart.append(point);});
    box.append(chart,legend([['Latest contact',colors[0]],['Enrolled','#35b59a']]));
    const detail=el('details',null,'chart-explanation');detail.append(el('summary','What this chart measures'),el('p','A snapshot of each visible device’s latest check-in date and enrollment date. Each device contributes at most once to each series. This is not a history of all check-ins or a measure of uptime.','hint'),table(['UTC date','Latest contact','Enrolled'],days.map(d=>[d.day,d.latest_contact,d.enrolled])));box.append(detail);return box;
  }
  function accessChart(access){
    const box=panel('Device Access');box.classList.add('chart-panel','access-chart');const items=[['Active',access.active],['Awaiting enrollment',access.pending],['Suspended',access.suspended],['Blocked',access.blocked]],total=items.reduce((n,[,value])=>n+value,0);
    const chart=svg('svg',{viewBox:'0 0 240 220',role:'img','aria-label':items.map(([label,value])=>label+': '+value).join(', ')}),group=svg('g',{transform:'rotate(-90 120 110)',fill:'none','stroke-width':35});group.append(svg('circle',{cx:120,cy:110,r:70,class:'donut-track'}));let offset=0;const circumference=2*Math.PI*70;
    if(total)items.forEach(([label,value],i)=>{if(!value)return;const length=value/total*circumference,gap=items.filter(([,n])=>n>0).length>1?Math.min(3,length*.15):0,arc=svg('circle',{cx:120,cy:110,r:70,stroke:colors[i],'stroke-dasharray':Math.max(0,length-gap)+' '+circumference,'stroke-dashoffset':-offset});arc.append(svg('title',{},label+': '+value));group.append(arc);offset+=length;});chart.append(group);
    if(!total)chart.append(svg('text',{x:120,y:114,'text-anchor':'middle'},'No devices yet'));
    box.append(chart,legend(items.map(([label,value],i)=>[label+' · '+value,colors[i]])));return box;
  }
  async function render(epoch){
    const main=$('main');main.classList.add('dashboard-page');
    const hero=el('section',null,'experience-hero'),light=el('div',null,'hero-light');light.setAttribute('aria-hidden','true');
    for(let i=0;i<5;i++)light.append(el('i'));
    const greeting=el('span','WELCOME BACK, '+(state.user.display_name||'there').split(' ')[0].toUpperCase(),'hero-eyebrow');
    const title=el('h1');title.append(document.createTextNode('Your service.'),el('br'),el('span','Beautifully connected.'));
    const search=button('',()=>WorkspaceSearch.open(),'hero-search');search.append(icon('customers'),el('span','Find a customer, device, or your next step'),el('kbd','⌘ K'));search.setAttribute('aria-label','Find a customer');
    hero.append(light,greeting,title,el('p','Less managing. More making someone’s day.'),search);
    main.replaceChildren(hero);
    const scope=el('div',null,'home-scope');scopePicker(scope);main.append(scope);
    const loading=el('p','Loading workspace activity…','hint');main.append(loading);
    const stats=await api('/api/overview?'+scopeQuery().slice(1));if(epoch!==state.epoch)return;loading.remove();
    const pulse=el('section',null,'experience-pulse');pulse.setAttribute('aria-label','Your workspace at a glance');
    for(const[label,value,hash]of [['Customers',stats.customers,'customers'],['Connected devices',stats.connected,'devices/online'],['Open connections',stats.recovery_holds,'recovery-holds'],['Payments to review',stats.payment_review,'renewals/payments']]){
      const item=el('a');item.href='#'+hash;item.append(el('strong',String(value)),el('span',label),el('span','↗','pulse-arrow'));pulse.append(item);
    }main.append(pulse);
    const section=el('div',null,'experience-section-heading');section.append(el('h2','Make great service happen.'),el('span','Your everyday essentials'));main.append(section);
    const start=el('section',null,'experience-destinations');start.setAttribute('aria-label','Start a task');
    for(const [title,note,label,hash,glyph]of [
      ['People first.','Every customer. Their devices. One place to help.','Your customers','customers','customers'],
      ['Bring it online.','One approval. A clear path back to watching.','Connections','recovery-holds','devices'],
      ['Make it yours.','Your name. Your look. An app they’ll love to open.','Your app studio','branding','profiles'],
    ]){
      const task=el('a',null,'destination-card');task.href='#'+hash;
      const art=el('div',null,'destination-art');art.setAttribute('aria-hidden','true');
      if(glyph==='customers'){for(const letter of ['A','M','J'])art.append(el('span',letter,'art-person'));}
      else if(glyph==='devices'){const screen=el('div',null,'art-screen');screen.append(icon('devices'),el('span','YOUR DEVICES'));art.append(el('i',null,'art-orbit'),screen);}
      else{const app=el('div',null,'art-app');app.append(el('strong','E'),el('span','YOUR BRAND'));art.append(app,el('i',null,'art-orbit'));}
      task.append(el('span',label,'destination-label'),el('span','↗','destination-arrow'),art,el('h2',title),el('p',note));start.append(task);
    }main.append(start);
    const queue=panel('Your next actions');queue.classList.add('dashboard-queue');
    function row(title,note,label,hash){const item=el('div',null,'summary-row'),text=el('div');text.append(el('h3',title),el('p',note));item.append(text,button(label,()=>{location.hash=hash;},'review-button'));queue.append(item);}
    for(const request of stats.recovery_requests)row(request.label||'Device connection',[request.model,'Connection in progress'].filter(Boolean).join(' · '),'Open connection','recovery-holds');
    if(stats.recovery_holds>stats.recovery_requests.length)row('More recovery requests',stats.recovery_holds+' pending across this scope','View all','recovery-holds');
    if(stats.payment_review)row('Payment & renewal review',stats.payment_review+' order(s) require review. Open the appropriate payment workspace.','Open payments','renewals/payments');
    if(!stats.recovery_holds&&!stats.payment_review){
      const clear=el('div',null,'queue-clear');clear.append(el('span','✓','queue-clear-symbol'),el('h3','You’re caught up.'),el('p','No device connections or payments are waiting for review.','subtle'));queue.append(clear);
    }
    const fleet=panel('Your devices'),lower=el('div',null,'home-work-grid');lower.append(queue,fleet);main.append(lower);
    const trends=el('details',null,'home-trends');trends.append(el('summary','Explore device activity'),activityChart(stats.activity));main.append(trends,el('p','A connected device has recently contacted the service. A requested action is complete only after the app confirms it.','dashboard-footnote'));
    try {const data=await api('/api/devices?page=1'+scopeQuery());if(epoch!==state.epoch)return;
      for(const d of data.items.slice(0,4)){const link=el('a',null,'home-device'),identity=el('div');link.href='#device/'+d.id;identity.append(el('strong',d.label||d.model||'Device'),el('span',d.customer_name||d.line_username||'','cell-sub'));link.append(icon('devices'),identity,badge(d.presence),el('span','↗'));fleet.append(link);}
      if(!data.items.length)fleet.append(el('p','Your devices will appear here when customers connect.','empty'));
      const all=el('a','View all devices →','text-link');all.href='#devices';fleet.append(all);
    }catch(e){if(epoch===state.epoch)fleet.append(el('p',e.message,'error'));}
  }
  root.ControlDashboard={render};
})(window);
