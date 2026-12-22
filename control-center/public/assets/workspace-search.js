(function(root){
  'use strict';
  let generation=0,timer;
  function close(){generation++;clearTimeout(timer);document.getElementById('workspace-search-modal')?.close();}
  function open(){
    if(!state.user)return;
    let dialog=document.getElementById('workspace-search-modal');
    if(dialog?.open){document.getElementById('workspace-search-input').focus();return;}
    if(!dialog){
      dialog=el('dialog',null,'search-dialog');dialog.id='workspace-search-modal';dialog.setAttribute('aria-labelledby','workspace-search-title');
      const head=el('div',null,'modal-heading'),title=el('h2','Find a customer or device');title.id='workspace-search-title';head.append(title,button('Close',close,'quiet'));
      const input=el('input');input.type='search';input.id='workspace-search-input';input.placeholder='Name, username, device or model';input.setAttribute('aria-label','Search customers and devices');input.autocomplete='off';
      const status=el('p','','search-help');status.setAttribute('role','status');status.id='workspace-search-status';
      const results=el('div',null,'search-results');results.id='workspace-search-results';
      dialog.append(head,input,status,results);document.body.append(dialog);
      dialog.addEventListener('close',()=>{generation++;clearTimeout(timer);input.value='';results.replaceChildren();});
      input.addEventListener('input',()=>{const turn=++generation;clearTimeout(timer);timer=setTimeout(()=>search(input.value.trim(),turn),250);});
      input.addEventListener('keydown',event=>{if(event.key==='ArrowDown'){event.preventDefault();results.querySelector('a')?.focus();}if(event.key==='Enter'){event.preventDefault();clearTimeout(timer);search(input.value.trim(),++generation);}});
      dialog.addEventListener('click',event=>{if(event.target.closest('a'))close();});
    }
    dialog.showModal();search('',++generation);document.getElementById('workspace-search-input').focus();
  }
  function row(title,note,hash){
    const a=el('a',null,'search-result');a.href='#'+hash;const text=el('div');text.append(el('strong',title),el('small',note));a.append(text,el('span','→'));return a;
  }
  async function search(query,turn){
    const results=document.getElementById('workspace-search-results'),status=document.getElementById('workspace-search-status'),dialog=document.getElementById('workspace-search-modal');
    if(!dialog.open)return;
    results.replaceChildren();
    results.removeAttribute('aria-busy');
    if(!query){
      status.textContent='Search your current workspace, or jump straight to a task.';
      for(const [title,note,hash]of [['Help a customer','Find their account and connected devices','customers'],['Resolve a connection','Review requests and follow reconnection progress','recovery-holds'],['Review payments','Payments, renewals and exceptions','renewals/payments'],['Manage your app','Branding, downloads and releases','branding']])
        results.append(row(title,note,hash));
      return;
    }
    status.textContent='Searching…';results.setAttribute('aria-busy','true');
    const epoch=state.epoch;
    const found=await Promise.allSettled([
      api('/api/customers?search='+encodeURIComponent(query)+scopeQuery()),
      api('/api/devices?visibility=all&search='+encodeURIComponent(query)+scopeQuery()),
    ]);
    if(turn!==generation||epoch!==state.epoch||!dialog.open)return;
    results.removeAttribute('aria-busy');
    let count=0,failed=0;
    for(let i=0;i<found.length;i++){
      const result=found[i];
      if(result.status==='rejected'){failed++;results.append(el('p',(i?'Device':'Customer')+' search is unavailable. '+result.reason.message,'error'));continue;}
      const items=result.value.items.slice(0,6);if(!items.length)continue;
      results.append(el('h3',i?'Devices':'Customers'));
      for(const item of items){
        count++;
        results.append(i?row(item.label||item.model||'Device',item.line_username||item.customer_name||'Verified account','device/'+item.id):row(item.line_username||item.name,item.tenant_name||'Customer account','customer/'+item.id));
      }
    }
    status.textContent=count?'Showing '+count+' matches.':failed?'Search could not be completed. Try again.':'No matches. Try a username, shorter name or device model.';
  }
  root.WorkspaceSearch={open,close};
  document.addEventListener('keydown',event=>{
    if((event.ctrlKey||event.metaKey)&&event.key.toLowerCase()==='k'&&state.user){event.preventDefault();open();}
  });
  window.addEventListener('hashchange',close);
})(window);
