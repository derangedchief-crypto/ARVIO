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
    const main=$('main');main.classList.add('dashboard-page');const head=el('div',null,'page-heading dashboard-toolbar'),intro=el('div');intro.append(el('span','YOUR SERVICE, SIMPLIFIED','welcome-label'),el('h1','Welcome back, '+(state.user.display_name||'there').split(' ')[0]+'.'),el('p','Start with a customer. We’ll put the right tools in front of you.'));head.append(intro,button('Find a customer',()=>WorkspaceSearch.open(),'primary'));main.replaceChildren(head);scopePicker(main);
    const loading=el('p','Loading workspace activity…','hint');main.append(loading);
    const stats=await api('/api/overview?'+scopeQuery().slice(1));if(epoch!==state.epoch)return;loading.remove();
    const start=el('section',null,'start-workspace');start.setAttribute('aria-label','Start a task');
    for(const [title,note,label,hash,glyph]of [
      ['Help a customer','Find their account, check their devices, and solve the problem.','Find customer','customers','customers'],
      ['Connect a device','See what’s waiting, approve the right device, and follow it online.','Open connections','recovery-holds','devices'],
      ['Grow your service','Manage trial contacts and get new customers started.','Manage trials','trials/contacts','profiles'],
    ]){
      const task=el('a',null,'start-task');task.href='#'+hash;const symbol=el('span',null,'start-task-symbol');symbol.append(icon(glyph));task.append(symbol,el('h2',title),el('p',note),el('span',label+' →','start-task-action'));start.append(task);
    }main.append(start);
    const queue=panel('Your next actions');queue.classList.add('dashboard-queue');
    function row(title,note,label,hash){const item=el('div',null,'summary-row'),text=el('div');text.append(el('h3',title),el('p',note));item.append(text,button(label,()=>{location.hash=hash;},'review-button'));queue.append(item);}
    for(const request of stats.recovery_requests)row(request.label||'Device connection',[request.model,'Connection in progress'].filter(Boolean).join(' · '),'Open connection','recovery-holds');
    if(stats.recovery_holds>stats.recovery_requests.length)row('More recovery requests',stats.recovery_holds+' pending across this scope','View all','recovery-holds');
    if(stats.payment_review)row('Payment & renewal review',stats.payment_review+' order(s) require review. Open the appropriate payment workspace.','Open payments','renewals/payments');
    if(!stats.recovery_holds&&!stats.payment_review){
      const clear=el('div',null,'queue-clear');clear.append(el('span','✓','queue-clear-symbol'),el('h3','You’re caught up.'),el('p','No device connections or payments are waiting for review.','subtle'));queue.append(clear);
    }
    const activity=panel('At a glance'),metrics=el('div',null,'workspace-pulse');
    for(const[label,value,hash,note]of [['Customers',stats.customers,'customers','Verified accounts'],['Devices connected',stats.connected,'devices/online','Recent app contact'],['Open connections',stats.recovery_holds,'recovery-holds','Review or reconnection pending'],['Payments to review',stats.payment_review,'renewals/payments','Orders that need your attention']]){
      const item=el('a');item.href='#'+hash;item.append(el('strong',String(value)),el('span',label),el('small',note));metrics.append(item);
    }activity.append(metrics);
    const work=el('div',null,'home-work-grid');work.append(queue,activity);main.append(work);
    const lower=el('div',null,'analytics-grid');const tools=panel('Shape your service');
    for(const [title,note,hash] of [['Your app, your brand','Artwork, download links and app releases','branding'],['Set up once. Use it again.','Reusable channel layouts and device preferences','library'],['Make renewals easier','Manage plans, prices and payment options','renewals/plans']]){const link=el('a',null,'dashboard-tool');link.href='#'+hash;link.append(el('strong',title),el('span',note));tools.append(link);}
    const fleet=panel('Pick up with a device');fleet.append(el('p','Open a device to see its status and available support tools.','hint'));lower.append(fleet,tools);main.append(lower);
    const trends=el('details',null,'home-trends');trends.append(el('summary','Explore device activity'),activityChart(stats.activity));main.append(trends,el('p','A connected device has recently contacted the service. A requested action is complete only after the app confirms it.','dashboard-footnote'));
    try {const data=await api('/api/devices?page=1'+scopeQuery());if(epoch!==state.epoch)return;fleet.append(table(['Device / customer','Status',''],data.items.slice(0,4).map(d=>{const name=el('div');name.append(el('strong',d.label||d.model||'Device'),el('div',d.customer_name||d.line_username||'','cell-sub'));return [name,badge(d.presence),button('Manage →',()=>{location.hash='device/'+d.id;},'quiet')];})));}catch(e){if(epoch===state.epoch)fleet.append(el('p',e.message,'error'));}
  }
  root.ControlDashboard={render};
})(window);
