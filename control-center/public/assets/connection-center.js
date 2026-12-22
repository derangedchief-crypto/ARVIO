(function(root){
  'use strict';
  const stages={
    unidentified:{title:'Identify the previous device',note:'This app needs help finding its existing device record.'},
    ambiguous:{title:'Choose the correct device',note:'More than one record may belong to this installation.'},
    busy:{title:'Previous device is still active',note:'Keep the old installation closed before moving this connection.'},
    restricted:{title:'Device access needs attention',note:'Review the existing device’s access policy before reconnecting.'},
    owner_authorized:{title:'Approved. Waiting for the device.',note:'Approval is saved. Open the TV app and press Retry connection. No second approval is needed.'},
  };
  function recordLink(label,id){const a=el('a',label,'hub-card-action');a.href='#device/'+id;return a;}
  function progress(active){
    const list=el('ol',null,'connection-progress');list.setAttribute('aria-label','Connection progress');
    ['Review request','Approval saved','Device connected'].forEach((name,index)=>{const li=el('li',null,index<active?'complete':index===active?'current':'');if(index===active)li.setAttribute('aria-current','step');li.append(el('span',index<active?'✓':String(index+1)),el('strong',name));list.append(li);});return list;
  }
  async function render(epoch){
    const main=$('main');main.classList.add('connections-page');
    main.replaceChildren(heading('Device connections','A clear path from “I can’t connect” to a working device.'));
    const intro=el('section',null,'connection-intro'),copy=el('div');
    copy.append(el('span','HOW IT WORKS','eyebrow'),el('h2','Approve once. Follow it through.'),el('p','Match the app to its previous device, save your decision, then watch for the device to reconnect. Existing settings stay with the device.'));
    intro.append(copy,progress(0));main.append(intro);
    const toolbar=el('div',null,'connection-toolbar'),status=el('span','Loading connections…','subtle'),refresh=button('Refresh',()=>load().catch(showError),'quiet');
    toolbar.append(status,refresh);main.append(toolbar);
    const error=el('div');error.setAttribute('role','alert');main.append(error);
    const review=el('section',null,'connection-lane'),waiting=el('section',null,'connection-lane'),recent=el('section',null,'connection-lane'),restricted=el('details',null,'connection-policy-tools');
    main.append(review,waiting,recent,restricted);
    let page=1,policyPage=1,inFlight=false;
    function showError(e){if(epoch===state.epoch)error.replaceChildren(el('p',e.message,'error'));}
    async function decide(request){
      const beforeDialog=formCounter,actor=state.user?.id;
      const preview=await api('/api/recovery-holds/'+request.id);if(epoch!==state.epoch||beforeDialog!==formCounter||actor!==state.user?.id)return;
      if(request.recovery_state==='owner_authorized')return;
      const candidates=preview.devices.filter(d=>!d.hint_conflicts&&(d.policy==='active'||(state.user.role==='owner'&&d.policy==='removed')));
      const matches=preview.devices.filter(d=>d.hint_matches);
      let selected=matches.length===1&&candidates.some(d=>d.id===matches[0].id)?matches[0]:null;
      modal('Connect this app to its previous device',[],async()=>{
        if(!selected)throw new Error('Choose the actual device this app belongs to.');
        if(!confirmation.checked)throw new Error('Confirm the selected record belongs to this same physical device.');
        await api('/api/recovery-holds/'+request.id,{action:selected.policy==='removed'?'restore_allow':'allow',device_id:selected.id,expected_revision:preview.expected_revision,confirm:true});
        toast('Approval saved. Waiting for the device to reconnect.');await load();
      },'Approve connection');
      const form=$('modal-form'),body=el('div',null,'connection-review');
      const incoming=el('div',null,'incoming-device');incoming.append(icon('devices'),el('span','APP REQUESTING CONNECTION','eyebrow'),el('h3',preview.model||request.model||'Device'),el('p',request.line_username||'Verified customer account','subtle'));
      body.append(incoming,el('h3','Which existing device is this?'),el('p','Choose by the physical device you are helping. A matching name alone does not confirm its identity.','hint'));
      const options=el('div',null,'connection-candidates');
      const confirmation=el('input');confirmation.type='checkbox';confirmation.id='connection-identity-confirm';
      const confirmLabel=el('label',null,'connection-confirm'),confirmText=el('span');
      confirmLabel.htmlFor=confirmation.id;confirmLabel.append(confirmation,confirmText);
      function updateSelection(){
        confirmText.textContent=selected?.policy==='removed'?'I confirm this is the same physical device. Restore its access and reconnect it.':'I confirm this record belongs to the same physical device.';
        form.querySelector('button[type="submit"]').disabled=!selected;
      }
      for(const candidate of candidates){
        const option=el('label',null,'connection-candidate'),radio=el('input');radio.type='radio';radio.name='previous_device';radio.value=candidate.id;radio.checked=selected?.id===candidate.id;
        const text=el('div');text.append(el('strong',candidate.label||candidate.model),el('span',(candidate.model||'Device')+' · '+candidate.id.slice(-8),'cell-sub'),el('span','Last connected '+date(candidate.last_seen_at),'cell-sub'));
        const flag=el('span',candidate.hint_matches?'Verified recovery match':candidate.policy==='removed'?'Restore required':'Identity needs your confirmation','candidate-status');
        option.append(radio,text,flag);radio.addEventListener('change',()=>{selected=candidate;confirmation.checked=false;updateSelection();});options.append(option);
      }
      body.append(options);
      if(!candidates.length)body.append(el('p','No compatible device record is currently available. Check the account, app version and existing device access before trying again.','notice warning'));
      if(preview.devices.some(d=>d.hint_conflicts))body.append(el('p','Records known to belong to a different device have been excluded.','hint'));
      body.append(confirmLabel);
      const details=el('details',null,'inline-help');details.append(el('summary','Technical request details'),detailRows([['Installation',preview.installation_id],['App',request.app_package],['App version',request.app_version]]));body.append(details);
      form.insertBefore(body,form.firstChild);updateSelection();
    }
    async function reject(request){
      const beforeDialog=formCounter,actor=state.user?.id;
      const preview=await api('/api/recovery-holds/'+request.id);if(epoch!==state.epoch||beforeDialog!==formCounter||actor!==state.user?.id)return;
      modal('Decline this connection request',[
        {key:'decision',label:'Confirm your decision',options:[['','Choose…'],['reject','Decline this request; keep existing devices unchanged']]},
      ],async values=>{
        if(values.decision!=='reject')throw new Error('Confirm whether to decline this request.');
        await api('/api/recovery-holds/'+request.id,{action:'reject',expected_revision:preview.expected_revision,confirm:true});await load();toast('Connection request declined.');
      },'Decline request');
    }
    function requestCard(request){
      const info=stages[request.recovery_state]||{title:'Review this connection',note:'Check the request and choose the correct existing device.'},approved=request.recovery_state==='owner_authorized';
      const card=el('article',null,'connection-card'),top=el('div',null,'connection-card-top'),identity=el('div'),symbol=el('span',null,'device-avatar');symbol.append(icon('devices'));
      identity.append(el('span',request.line_username||'Verified customer account','eyebrow'),el('h3',request.model||request.label||'Device'));top.append(symbol,identity,el('span',approved?'Approved':'Needs attention','badge '+(approved?'active':'pending')));card.append(top);
      const message=el('div',null,'connection-message');message.append(el('strong',info.title),el('p',info.note));card.append(message,progress(approved?1:0));
      const footer=el('div',null,'connection-card-footer');footer.append(el('span','Last request '+date(request.last_request_at),'subtle'));
      if(!approved){const actions=el('div',null,'actions');actions.append(button('Review device',()=>decide(request).catch(showError),'primary'),button('Decline',()=>reject(request).catch(showError),'quiet'));footer.append(actions);}
      card.append(footer);return card;
    }
    async function load(next=page,nextPolicy=policyPage){
      if(inFlight||epoch!==state.epoch)return;inFlight=true;refresh.disabled=true;
      try{
        const data=await api('/api/recovery-holds?page='+next+'&restricted_page='+nextPolicy);if(epoch!==state.epoch)return;
        page=next;policyPage=nextPolicy;error.replaceChildren();status.textContent=data.total+' open '+(data.total===1?'connection':'connections')+' · Refreshes automatically';
        const needs=data.items.filter(r=>r.recovery_state!=='owner_authorized'),approved=data.items.filter(r=>r.recovery_state==='owner_authorized');
        review.replaceChildren(el('h2','Ready for your review'));waiting.replaceChildren(el('h2','Waiting for the device'));
        for(const r of needs)review.append(requestCard(r));
        for(const r of approved)waiting.append(requestCard(r));
        if(!needs.length)review.append(el('p',data.total?'No requests on this page need a new decision.':'No connection requests need a decision right now.','connection-empty'));
        waiting.hidden=!approved.length;
        if(data.pages>1)review.append(pagination(data,n=>load(n,policyPage)));
        recent.replaceChildren(el('h2','Recent outcomes'));
        const labels={awaiting_delivery:'Connection approved — delivering app access',awaiting_checkin:'App access received — waiting for first check-in',connected:'Reconnected successfully',superseded:'Replaced by a newer installation'};
        for(const r of data.recent_recoveries||[]){
          const card=el('article',null,'connection-outcome'),text=el('div');
          text.append(el('strong',r.model||'Device'),el('p',labels[r.connection_stage]||'Checking connection'),el('span','Last device contact '+date(r.last_seen_at),'subtle'));card.append(el('span',r.connection_stage==='connected'?'✓':'…','outcome-symbol'),text,recordLink('Open device →',r.device_id));recent.append(card);
        }
        if(!data.recent_recoveries?.length)recent.append(el('p','When a device finishes reconnecting, you’ll see the result here. Recent outcomes are kept visible for seven days.','connection-empty'));
        restricted.replaceChildren(el('summary','Manage device access restrictions'));
        restricted.append(el('p','A paused, blocked or removed device needs an explicit access decision. Opening a request never changes those policies automatically.','hint'));
        for(const d of data.restricted_devices){const row=el('div',null,'connection-policy-row');row.append(el('span',(d.label||d.model)+' · '+d.policy),recordLink('Open access controls →',d.id));restricted.append(row);}
        if(data.restricted_pagination?.pages>1)restricted.append(pagination(data.restricted_pagination,n=>load(page,n)));
      }finally{inFlight=false;refresh.disabled=false;}
    }
    await load();
    async function refreshStatus(){if(epoch!==state.epoch)return;try{await load();}catch(e){showError(e);}if(epoch===state.epoch)setTimeout(refreshStatus,10000);}
    setTimeout(refreshStatus,10000);
  }
  root.ConnectionCenter={render};
})(window);
