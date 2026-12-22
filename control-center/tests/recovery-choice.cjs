const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const source = fs.readFileSync(require('node:path').join(__dirname, '../public/assets/app.js'), 'utf8');
const fn = source.slice(source.indexOf('async function recoveryHolds(epoch) {'), source.indexOf('async function enrollments(epoch) {'));
async function scenario(role, approved=false) {
  const buttons = [], writes = [], notices = [], texts = [];
  let dialog;
  const node = () => ({append(){},replaceChildren(){},prepend(value){notices.push(value);}});
  const request = {id:'request',model:'Onn TV',installation_id:'new-tv',recovery_state:approved?'owner_authorized':'unidentified'};
  const preview = {model:'Onn TV',installation_id:'new-tv',expected_revision:'revision',devices:[
    {id:'phone',label:'Samsung phone',model:'Samsung',policy:'active',hint_conflicts:true,hint_matches:false},
    {id:'tv',label:'Old Onn',model:'Onn',policy:'removed',hint_conflicts:false,hint_matches:false},
  ]};
  const context = {
    state:{epoch:1,user:{role}},document:{},setTimeout:()=>{},
    $:node,heading:node,panel:node,detailRows:node,pagination:node,date:()=>'',toast:()=>{},
    el:(_tag,text)=>{texts.push(text);return Object.assign(node(),{text});},
    button:(label,callback)=>{buttons.push({label,callback});return node();},
    modal:(title,schema,save)=>{dialog={title,schema,save};},
    api:async(path,body)=>{
      if(body){writes.push(body);return {};}
      if(path.includes('?'))return {total:1,items:[request],restricted_devices:[],page:1,pages:1};
      return preview;
    },
  };
  vm.createContext(context);
  vm.runInContext(fn,context);
  await context.recoveryHolds(1);
  if(approved){
    assert(!buttons.some(b=>['Allow','Restore removed device','Reject'].includes(b.label)));
    assert(texts.includes('Approved — waiting for TV retry'));
    assert(texts.some(t=>t?.includes('No second approval is needed.')));
    assert.equal(writes.length,0);
    return;
  }
  await buttons.find(b=>b.label==='Allow').callback();
  if(role==='owner'){
    assert.equal(dialog.title,'Restore removed device and allow reconnection');
    assert.deepEqual(Array.from(dialog.schema[0].options, row=>row[0]),['','tv']);
    assert.equal(dialog.schema[0].value,'','Unknown identities must not be auto-selected');
    assert(notices.some(n=>n.text?.includes('Requesting device: Onn TV')));
    await dialog.save({device_id:'tv',confirmation:'yes'});
    assert.equal(writes[0].action,'restore_allow');
    assert.equal(writes[0].device_id,'tv');
  } else {
    assert.equal(dialog,undefined);
    assert.equal(writes.length,0);
    assert(!buttons.some(b=>b.label==='Restore removed device'));
  }
}
(async()=>{
  await scenario('owner');
  await scenario('reseller');
  await scenario('owner',true);
  console.log('PASS conflicting phone excluded; owner restore; reseller isolation; approved requests show waiting state without repeat approval');
})().catch(e=>{console.error(e);process.exitCode=1;});
