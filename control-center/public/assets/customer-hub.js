(function(root){
  'use strict';
  function link(label,hash,className=''){
    const node=el('a',label,className);node.href='#'+hash;return node;
  }
  function nameOf(customer){
    return customer.line_username||(/^Panel line [0-9]+$/.test(customer.name)?'Account awaiting its first check-in':customer.name)||'Customer';
  }
  function initials(name){return name.trim().split(/\s+/).slice(0,2).map(p=>p[0]).join('').toUpperCase();}
  function empty(title,description){
    const box=el('div',null,'hub-empty');box.append(icon('customers'),el('h2',title),el('p',description));return box;
  }
  function customerCard(c){
    const card=el('article',null,'customer-tile'),top=el('div',null,'customer-tile-top'),avatar=el('span',initials(nameOf(c)),'customer-avatar'),identity=el('div');
    identity.append(link(nameOf(c),'customer/'+c.id,'customer-tile-name'),el('span',c.tenant_name||'Your workspace','cell-sub'));
    top.append(avatar,identity);card.append(top);
    const note=el('div',null,'customer-tile-note');note.append(el('span','Account notes','eyebrow'),panelNotesCell(c));card.append(note);
    card.append(link('Open customer →','customer/'+c.id,'hub-card-action'));return card;
  }
  async function customers(epoch){
    const main=$('main');main.classList.add('customer-hub-page');
    main.replaceChildren(heading('Your customers','Find an account, see its devices, and help someone get back to watching.'));
    scopePicker(main);
    const form=el('form',null,'hub-search'),search=el('input'),submit=el('button','Find customer','primary');
    search.type='search';search.placeholder='Search by customer name, username or account reference';search.setAttribute('aria-label','Find customer');
    submit.type='submit';form.append(icon('customers'),search,submit);main.append(form);
    const summary=el('div',null,'hub-list-summary'),results=el('div'),pages=el('div');main.append(summary,results,pages);
    let generation=0;
    async function load(page=1){
      const turn=++generation;results.setAttribute('aria-busy','true');
      try{
        const data=await api('/api/customers?page='+page+'&search='+encodeURIComponent(search.value)+scopeQuery());
        if(epoch!==state.epoch||turn!==generation)return;
        summary.replaceChildren(el('span',data.total+' '+(data.total===1?'customer':'customers')),el('span','Accounts appear when customers connect their app.','subtle'));
        results.replaceChildren();results.className='customer-directory';
        if(!data.items.length)results.append(empty(search.value?'No matching customers':'Your customer workspace starts here',search.value?'Try their account username or a shorter name.':'When a customer connects the app, their account and devices will appear here automatically.'));
        else for(const c of data.items)results.append(customerCard(c));
        pages.replaceChildren(...(data.pages>1?[pagination(data,load)]:[]));
      }catch(error){if(epoch===state.epoch&&turn===generation)results.replaceChildren(panel('Customers could not be loaded',el('p',error.message,'error'),button('Try again',()=>load(page))));}
      finally{if(turn===generation)results.removeAttribute('aria-busy');}
    }
    form.onsubmit=event=>{event.preventDefault();load(1);};
    await load();
  }
  function deviceCard(d){
    const card=el('article',null,'device-tile');card.dataset.deviceId=d.id;
    const top=el('div',null,'device-tile-top'),symbol=el('div',null,'device-avatar'),title=el('div');symbol.append(icon('devices'));
    title.append(link(d.label||d.model||'Device','device/'+d.id,'device-tile-name'),el('span',d.model||'Device details not yet received','cell-sub'));top.append(symbol,title);card.append(top);
    const states=el('div',null,'device-tile-status');states.append(connectionBadge(d),el('span',d.policy==='active'?'Access allowed':d.policy==='removed'?'Access removed':'Access '+d.policy,'device-access '+d.policy));card.append(states);
    const facts=el('dl',null,'device-tile-facts');
    facts.append(el('dt','Customer'),el('dd',d.line_username||d.customer_name||'Verified customer'),el('dt','Last connected'),el('dd',d.last_seen_at?date(d.last_seen_at):'Waiting for first connection'));
    card.append(facts);
    const note=el('div',null,'device-tile-note');note.append(panelNotesCell(d));card.append(note);
    card.append(link('Open device →','device/'+d.id,'hub-card-action'));return card;
  }
  async function devices(epoch,customerId=null,initialPresence=''){
    const main=$('main');main.classList.add('customer-hub-page');
    let customer=null;
    if(customerId){
      customer=await api('/api/customers/'+customerId);if(epoch!==state.epoch)return;
      if(state.user.role==='owner'){await chooseWorkspace(customer.tenant_id);if(epoch!==state.epoch)return;state.workspaceScope=customer.tenant_id;}
    }
    main.replaceChildren(heading(customer?nameOf(customer):'Your devices',customer?'Everything you need to help this customer, in one place.':'See which devices are connected, check access, and open a device to help.'));
    if(customer){
      main.prepend(link('← All customers','customers','back-link'));workspaceTitle(customer.tenant_id);
      const profile=el('section',null,'customer-overview'),avatar=el('div',initials(nameOf(customer)),'customer-avatar large'),identity=el('div'),notes=el('div',null,'customer-overview-notes');
      identity.append(el('span','CUSTOMER ACCOUNT','eyebrow'),el('h2',nameOf(customer)),el('p',customer.external_reference||'Verified app account','subtle'));
      notes.append(el('span','Your private notes','eyebrow'),el('p',customer.notes||'Add a helpful note for the next time this customer needs you.'),button('Edit customer details',()=>customerForm(customer),'quiet'));
      profile.append(avatar,identity,notes);main.append(profile);
      const actions=el('div',null,'customer-journeys');
      for(const [title,description,hash] of [['Connection help','Review a device waiting to reconnect','recovery-holds'],['Payments & renewals','Find a payment or renewal that needs attention','renewals/payments'],['Activity history','Review recent account and device actions','audit']]){
        const action=link('',hash,'customer-journey');action.append(el('strong',title),el('span',description),el('span','↗','journey-arrow'));actions.append(action);
      }
      main.append(actions);
    }else scopePicker(main);
    const form=el('form',null,'hub-device-toolbar'),search=el('input'),presence=el('select'),policy=el('select'),submit=el('button','Search','primary');
    search.type='search';search.placeholder=customer?'Find one of this customer’s devices':'Search device, model or customer';search.setAttribute('aria-label','Search devices');
    presence.setAttribute('aria-label','Connection status');
    for(const [value,label]of [['','Any connection'],['online','Recently connected']]){const option=el('option',label);option.value=value;presence.append(option);}presence.value=initialPresence;
    policy.setAttribute('aria-label','Device access');
    for(const [value,label]of [['','All access states'],['active','Access allowed'],['suspended','Paused'],['blocked','Blocked'],['removed','Removed']]){const option=el('option',label);option.value=value;policy.append(option);}
    submit.type='submit';form.append(search,presence,policy,submit);main.append(form);
    const summary=el('div',null,'hub-list-summary'),results=el('div',null,'device-directory'),pages=el('div');main.append(summary,results,pages);
    let generation=0;
    async function load(page=1){
      const turn=++generation;results.setAttribute('aria-busy','true');
      try{
        const data=await api('/api/devices?page='+page+'&visibility=all&search='+encodeURIComponent(search.value)+'&presence='+presence.value+'&policy='+policy.value+scopeQuery()+(customer?'&customer_id='+customer.id:''));
        if(epoch!==state.epoch||turn!==generation)return;
        summary.replaceChildren(el('span',data.total+' '+(data.total===1?'device':'devices')),el('span','Connection status and access permission are shown separately.','subtle'));
        results.replaceChildren();
        if(!data.items.length)results.append(empty('No devices to show',search.value||presence.value||policy.value?'Try another search or clear the filters.':'Devices appear here after their first approved connection.'));
        else for(const d of data.items)results.append(deviceCard(d));
        pages.replaceChildren(...(data.pages>1?[pagination(data,load)]:[]));
      }catch(error){if(epoch===state.epoch&&turn===generation)results.replaceChildren(panel('Devices could not be loaded',el('p',error.message,'error'),button('Try again',()=>load(page))));}
      finally{if(turn===generation)results.removeAttribute('aria-busy');}
    }
    form.onsubmit=event=>{event.preventDefault();load(1);};presence.onchange=()=>load(1);policy.onchange=()=>load(1);
    if(state.user.role==='owner'&&!customer){
      const tools=el('details',null,'hub-administration');tools.append(el('summary','Device administration'));
      tools.append(el('p','Advanced controls for automatic reconnection and the retained-device list. Customer records are never deleted by a list reset.','hint'));
      tools.append(button('Open advanced device tools',()=>{location.hash='devices/administration';},'quiet'));main.append(tools);
    }
    await load();
  }
  root.CustomerHub={customers,devices};
})(window);
