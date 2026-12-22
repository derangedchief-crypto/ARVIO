const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {chromium} = require(process.env.PLAYWRIGHT_MODULE || '/tmp/opencode/control-center-browser-tools/node_modules/playwright');

(async()=>{
  const base=process.env.CONTROL_PREVIEW_URL;
  assert(['127.0.0.1','localhost'].includes(new URL(base).hostname),'Synthetic local fixtures only');
  const credentials=JSON.parse(fs.readFileSync(process.argv[2],'utf8'));
  assert.equal(credentials.email,'owner@preview.test');
  const output=process.env.CONTROL_REVIEW_OUTPUT||'/tmp/opencode/control-consumer-review';
  fs.mkdirSync(output,{recursive:true});
  const browser=await chromium.launch({headless:true});
  const errors=[],report=[];
  try{
    const page=await browser.newPage({viewport:{width:1440,height:1000}});
    page.on('pageerror',e=>errors.push(e.message));
    // Presentation fixtures only: this local preview has no renewal worker.
    // Backend payment execution is covered by the service integration suite.
    await page.route('**/api/renewals/catalog?*',route=>route.fulfill({json:{packages:[
      {id:101,name:'Synthetic monthly plan',duration:1,period:'month',max_connections:1,credits:1,funded:true},
    ]}}));
    await page.route('**/api/renewals/orders?*',route=>route.fulfill({json:{simulation_allowed:false,items:[
      {id:'1'.repeat(32),amount_minor:1500,currency:'USD',currency_exponent:2,payment_state:'paid',fulfilment_state:'fulfilled',mode:'sandbox'},
      {id:'2'.repeat(32),amount_minor:1500,currency:'USD',currency_exponent:2,payment_state:'verification_pending',fulfilment_state:'pending',mode:'sandbox'},
    ]}}));
    await page.goto(base);
    await page.waitForFunction(()=>window.CustomerHub&&window.ConnectionCenter&&window.WorkspaceSearch);
    assert(await page.evaluate(()=>[...document.styleSheets].some(s=>s.href?.includes('/experience.css')&&s.cssRules.length)),'Experience stylesheet must be loaded');
    await page.evaluate(()=>document.fonts.ready);
    await page.screenshot({path:path.join(output,'sign-in-1440.png'),fullPage:true});
    if(!await page.getByLabel('Email address',{exact:true}).count())
      await page.getByRole('button',{name:'Owner / existing Hub login',exact:true}).click();
    await page.getByLabel('Email address',{exact:true}).fill(credentials.email);
    await page.getByLabel('Password',{exact:true}).fill(credentials.password);
    await page.getByRole('button',{name:'Sign in',exact:true}).click();
    await page.locator('#shell').waitFor({state:'visible'});
    const sections=['overview','customers','devices','device/'+credentials.device_id,'recovery-holds','trials/contacts','renewals/payments','branding','library','addons','resellers','enrollments','audit','more'];
    for(const viewport of [{width:1440,height:1000},{width:390,height:844}]){
      await page.setViewportSize(viewport);
      for(const section of sections){
        await page.goto(base+'/?review='+encodeURIComponent(section)+'#'+section);
        await page.locator('#shell').waitFor({state:'visible'});
        try{await page.locator('#main h1').first().waitFor();}
        catch(error){
          await page.screenshot({path:path.join(output,'failed-'+section.replaceAll('/','-')+'.png'),fullPage:true});
          throw new Error(section+': '+error.message+'\n'+await page.locator('body').innerText()+'\nRuntime errors: '+errors.join('; '));
        }
        await page.waitForFunction(()=>document.querySelector('#main')?.getAttribute('aria-busy')!=='true');
        await page.waitForLoadState('networkidle');
        const metrics=await page.evaluate(()=>({
          title:document.querySelector('#main h1')?.textContent,
          overflow:document.documentElement.scrollWidth>innerWidth+1,
          errors:[...document.querySelectorAll('#main .error')].map(n=>n.textContent).filter(Boolean),
          navigationVisible:!!document.querySelector('#top-nav a')?.getClientRects().length&&getComputedStyle(document.querySelector('#top-nav')).display!=='none',
        }));
        report.push({section,width:viewport.width,...metrics});
        await page.screenshot({path:path.join(output,section.replaceAll('/','-')+'-'+viewport.width+'.png'),fullPage:true});
        if(!process.env.CONTROL_AUDIT_ONLY){
          assert(!metrics.overflow,'Horizontal page overflow: '+section+' @ '+viewport.width);
          assert.equal(metrics.errors.length,0,'Unexpected page error: '+section+' '+metrics.errors.join('; '));
          if(viewport.width>1000)assert(metrics.navigationVisible,'Desktop navigation must be discoverable: '+section);
        }
      }
    }
    await page.setViewportSize({width:1440,height:1000});
    await page.goto(base+'/?review=appearance#overview');
    await page.locator('.experience-hero h1').waitFor();
    await page.getByRole('button',{name:'Switch to light theme',exact:true}).click();
    assert.equal(await page.locator('html').getAttribute('data-theme'),'light');
    await page.screenshot({path:path.join(output,'overview-light-1440.png'),fullPage:true});
    await page.getByRole('button',{name:'Switch to dark theme',exact:true}).click();
    await page.setViewportSize({width:950,height:900});
    await page.getByRole('button',{name:'Open navigation',exact:true}).click();
    await page.locator('#navigation').getByRole('link',{name:'Customers',exact:true}).click();
    await page.getByRole('heading',{name:'Your customers',exact:true}).waitFor();
    assert.equal(await page.locator('#nav-toggle').getAttribute('aria-expanded'),'false','Selecting a page closes the mobile drawer');
    await page.locator('.customer-tile-name').first().click();
    await page.locator('.customer-overview').waitFor();
    await page.locator('.device-tile-name').first().click();
    await page.getByRole('button',{name:/Fix playback/}).waitFor();
    await page.getByRole('button',{name:/Fix playback/}).click();
    await page.getByRole('heading',{name:'Playback',exact:true}).waitFor();
    await page.getByRole('button',{name:'Search customers and devices',exact:true}).click();
    await page.getByRole('searchbox',{name:'Search customers and devices',exact:true}).fill('TEST');
    await page.locator('.search-results .search-result').first().waitFor();
    await page.getByRole('button',{name:'Close',exact:true}).click();
    assert.equal(await page.locator('#workspace-search-modal').evaluate(n=>n.open),false);
    // Exercise the new review UI with synthetic request/candidate states.
    const requestId='a'.repeat(32),removedId='b'.repeat(32),conflictId='c'.repeat(32),blockedId='d'.repeat(32);
    let approved=false,approvals=0;
    await page.route('**/api/recovery-holds?*',r=>r.fulfill({json:{
      items:[{id:requestId,model:'Synthetic recovery TV',line_username:'preview-account',recovery_state:approved?'owner_authorized':'ambiguous'}],
      total:1,page:1,pages:1,restricted_devices:[],recent_recoveries:[],
    }}));
    await page.route('**/api/recovery-holds/'+requestId,async r=>{
      if(r.request().method()==='POST'){
        const payload=r.request().postDataJSON();
        assert.equal(payload.action,'restore_allow');
        assert.equal(payload.device_id,removedId);
        assert.equal(payload.confirm,true);
        assert.equal(payload.expected_revision,7);
        approvals++;approved=true;return r.fulfill({json:{}});
      }
      return r.fulfill({json:{expected_revision:7,model:'Synthetic recovery TV',installation_id:requestId,devices:[
        {id:credentials.device_id,label:'Existing active TV',model:'Active fixture',policy:'active',hint_matches:true},
        {id:removedId,label:'Removed TV to restore',model:'Removed fixture',policy:'removed'},
        {id:conflictId,label:'Wrong physical device',model:'Conflict fixture',policy:'active',hint_conflicts:true},
        {id:blockedId,label:'Blocked matching TV',model:'Blocked fixture',policy:'blocked',hint_matches:true},
      ]}});
    });
    await page.goto(base+'/?review=connection-flow#recovery-holds');
    await page.getByRole('button',{name:'Review device',exact:true}).click();
    await page.getByRole('heading',{name:'Connect this app to its previous device',exact:true}).waitFor();
    assert.equal(await page.locator('.connection-candidate input:checked').count(),0,'Restricted matches must not turn ambiguous identity into an automatic selection');
    assert.equal(await page.getByText('Wrong physical device',{exact:true}).count(),0,'Known conflicting devices are excluded');
    assert.equal(await page.getByRole('button',{name:'Approve connection',exact:true}).isDisabled(),true);
    await page.locator('.connection-candidate').filter({hasText:'Removed TV to restore'}).click();
    await page.locator('#connection-identity-confirm').check();
    await page.getByRole('button',{name:'Approve connection',exact:true}).click();
    await page.getByText('Approved. Waiting for the device.',{exact:true}).waitFor();
    assert.equal(approvals,1,'One approval request per decision');
    assert.equal(await page.getByRole('button',{name:'Review device',exact:true}).count(),0,'Approved requests do not offer repeat approval');
    await page.screenshot({path:path.join(output,'connection-approved-950.png'),fullPage:true});
    await page.getByRole('button',{name:'Sign out',exact:true}).click();
    await page.getByRole('button',{name:'Owner / existing Hub login',exact:true}).click();
    await page.getByLabel('Email address',{exact:true}).fill(credentials.brand_email);
    await page.getByLabel('Password',{exact:true}).fill(credentials.brand_password);
    await page.getByRole('button',{name:'Sign in',exact:true}).click();
    await page.locator('#shell').waitFor({state:'visible'});
    assert.equal(await page.locator('#navigation').getByRole('link',{name:'Resellers',exact:true}).count(),0);
    approved=false;
    await page.goto(base+'/?review=reseller-connections#recovery-holds');
    await page.getByRole('button',{name:'Review device',exact:true}).click();
    await page.getByRole('heading',{name:'Connect this app to its previous device',exact:true}).waitFor();
    assert.equal(await page.locator('.connection-candidate').count(),1,'Resellers can only choose eligible active records');
    assert.equal(await page.getByText('Removed TV to restore',{exact:true}).count(),0,'Restore is owner-only');
    await page.getByRole('button',{name:'Cancel',exact:true}).click();
    assert.equal(approvals,1,'Reseller review does not change device policy');
    fs.writeFileSync(path.join(output,'report.json'),JSON.stringify({pages:report,errors},null,2));
    assert.deepEqual(errors,[],'Browser runtime errors');
    console.log('Reviewed '+report.length+' owner page/viewport combinations. Report: '+output);
  }finally{await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1;});
