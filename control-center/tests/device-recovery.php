<?php
declare(strict_types=1);

function deviceRecoveryCases(array &$tests,ControlCenter\Application $app,ControlCenter\Config $config,array $owner,array $other,string $fixture):void {
    $tenant=null;$actor=null;$panel='95551';$proofs=new ControlCenter\EnrollmentProof($config,new ControlCenter\Secrets($config));
    $window=new ControlCenter\DeviceListWindow($app->db,$app->auth);
    $identity=static function(?string $account=null):array{
        $private=openssl_pkey_new(['private_key_type'=>OPENSSL_KEYTYPE_EC,'curve_name'=>'prime256v1']);
        $public=preg_replace('~-----[^\n]+-----|\s~','',openssl_pkey_get_details($private)['key']);
        return ['private'=>$private,'public'=>$public,'key'=>hash('sha256',base64_decode($public)),'install'=>ControlCenter\Database::id(),'account'=>$account??bin2hex(random_bytes(32))];
    };
    $body=static function(array $id,?string $hint=null,string $package='com.arvio.tv.test',?string $reseller=null,?string $audience=null)use($app,$config,$proofs,$panel):array{
        $nonce=$app->enrollment->challenge(['installation_id'=>$id['install'],'key_fingerprint'=>$id['key'],'app_package'=>$package],'127.0.0.91')['challenge'];
        $claim=['v'=>1,'iss'=>'extreme-activation','aud'=>$audience??$config->origin(),'sub'=>$id['account'],'hint'=>'…recovery','install'=>$id['install'],'key'=>$id['key'],'package'=>$package,'challenge'=>hash('sha256',$nonce),'iat'=>time(),'exp'=>time()+60,'jti'=>ControlCenter\Database::id(),
            'panel'=>['customer_id'=>(string)(hexdec(substr($id['account'],0,12))+1),'reseller_id'=>$reseller??$panel,'reseller_username'=>'recovery-fixture']];
        $encode=static fn(string $s)=>rtrim(strtr(base64_encode($s),'+/','-_'),'=');
        $payload=$encode(json_encode($claim,JSON_UNESCAPED_SLASHES|JSON_THROW_ON_ERROR));
        $proof='ec1.'.$payload.'.'.$encode(hash_hmac('sha256','proof-v1.'.$payload,hex2bin($proofs->bridgeSecret()),true));
        openssl_sign(ControlCenter\EnrollmentProof::signingText($nonce,$proof,$id['install'],$package,$id['key'],$hint),$signature,$id['private'],OPENSSL_ALGO_SHA256);
        return ['challenge'=>$nonce,'proof'=>$proof,'public_key'=>$id['public'],'signature'=>base64_encode($signature),'label'=>'Recovery fixture','model'=>'Fixture TV','os_version'=>'Android fixture','app_version'=>'future-fixture']+($hint===null?[]:['recovery_hint'=>$hint]);
    };
    $register=static fn(array $id,?string $hint=null)=>$app->enrollment->register($body($id,$hint),'127.0.0.91');
    // Conservative mode remains supported for sites choosing owner review of
    // every unidentified legacy installation. Normal/default mode admits extras.
    $legacyConfig=new ControlCenter\Config($config->root,array_replace($config->values,['automatic_additional_devices'=>false]));
    $legacyApp=new ControlCenter\Application($legacyConfig);
    $legacyRegister=static fn(array $id,?string $hint=null)=>$legacyApp->enrollment->register($body($id,$hint),'127.0.0.91');
    $poll=static fn(array $r)=>$app->enrollment->poll(['request_id'=>$r['request_id'],'poll_token'=>$r['poll_token']],'127.0.0.91');
    $quiet=static function(string $id)use($app):void{
        $app->db->query('UPDATE devices SET last_seen_at=DATE_SUB(UTC_TIMESTAMP(),INTERVAL 10 MINUTE) WHERE id=?',[$id]);
        $app->db->query('UPDATE device_recovery_hints SET updated_at=DATE_SUB(UTC_TIMESTAMP(),INTERVAL 10 MINUTE) WHERE device_id=?',[$id]);
    };
    $count=static fn()=>(int)$app->db->query('SELECT COUNT(*) FROM devices')->fetchColumn();
    $tests['recovery fixture setup remains owner controlled and default off']=function()use($app,$owner,$other,$window,&$tenant,&$actor,$panel):void{
        same(false,$window->state()['recovery_enabled']);
        problem(403,fn()=> $window->setRecovery($other,['enabled'=>true]));
        $tenant=$app->management->createReseller($owner,['company'=>'Recovery fixture','name'=>'Recovery operator','email'=>'recovery-fixture@example.test','password'=>'Synthetic-Recovery-Password-42!','device_limit'=>100]);
        $actor=$app->db->one('SELECT * FROM users WHERE tenant_id=?',[$tenant['id']]);
        $app->db->query('INSERT INTO panel_resellers (panel_id,tenant_id,username,linked_by) VALUES (?,?,?,?)',[$panel,$tenant['id'],'recovery-fixture',$owner['id']]);
        $app->enrollment->setEnabled($owner,['enabled'=>true]);$window->setRecovery($owner,['enabled'=>true]);
    };
    $tests['unique inactive recovery keeps record notes assignment and restrictions and retires old credentials']=function()use($app,$owner,$identity,$register,$poll,$quiet,$count):void{
        foreach(['active','suspended','blocked'] as $policy){
            $a=$identity();$hint=hash('sha256',$a['install']);$old=$poll($register($a,$hint));$id=$old['device_id'];
            $app->management->updateDevice($owner,$id,['label'=>'Custom retained name','notes'=>'Keep my notes','policy'=>$policy]);
            $before=$app->db->one('SELECT * FROM devices WHERE id=?',[$id]);$quiet($id);$total=$count();
            $b=$identity($a['account']);$new=$poll($register($b,$hint));same('approved',$new['status']);same($id,$new['device_id']);same($total,$count());
            $after=$app->db->one('SELECT * FROM devices WHERE id=?',[$id]);
            foreach(['label','notes','tenant_id','customer_id','policy','enrolled_at'] as $key)same($before[$key],$after[$key]);
            same($b['install'],$after['installation_id']);same($b['key'],$after['key_fingerprint']);
            problem(401,fn()=> $app->commands->deviceIdentity($old['credential']));same($id,$app->commands->deviceIdentity($new['credential'])['id']);
            same($policy,$app->commands->checkIn($new['credential'],[],'127.0.0.91')['policy']);
        }
    };
    $tests['in-place version update retains online device identity without recovery hold even before hint backfill']=function()use($app,$owner,$identity,$body,$poll,$count):void{
        foreach([null,hash('sha256','upgrade-with-hint')] as $hint){
            $identityBefore=$identity();
            $request=$body($identityBefore,$hint);$request['app_version']='2.0.124';
            $registered=$app->enrollment->register($request,'127.0.0.91');$old=$poll($registered);$id=$old['device_id'];
            $app->management->updateDevice($owner,$id,['label'=>'Retained upgrade TV','notes'=>'Retained customer notes']);
            $before=$app->db->one('SELECT * FROM devices WHERE id=?',[$id]);$total=$count();
            $heartbeat=$app->commands->checkIn($old['credential'],['app_version'=>'2.0.132','capabilities'=>[]],'127.0.0.91');
            same($id,$heartbeat['device_id']);same('active',$heartbeat['policy']);
            // Also exercise credential re-registration while the same device is online.
            $request=$body($identityBefore,$hint);$request['app_version']='2.0.132';
            $again=$app->enrollment->register($request,'127.0.0.91');
            same('approved',$again['status']);same($registered['request_id'],$again['request_id']);check(empty($again['recovery_state']));
            same($id,$poll($again)['device_id']);same($total,$count());
            $after=$app->db->one('SELECT * FROM devices WHERE id=?',[$id]);
            foreach(['installation_id','key_fingerprint','app_package','customer_id','tenant_id','label','notes','policy','enrolled_at'] as $key)same($before[$key],$after[$key]);
            same(0,(int)$app->db->query("SELECT COUNT(*) FROM enrollment_requests WHERE account_ref=? AND status='pending' AND recovery_state IS NOT NULL",[$identityBefore['account']])->fetchColumn());
        }
    };
    $tests['online old installation is not silently displaced by a copied hint']=function()use($app,$identity,$register,$poll,$count):void{
        $a=$identity();$hint=hash('sha256',$a['install']);$old=$poll($register($a,$hint));$total=$count();
        $new=$register($identity($a['account']),$hint);same('pending',$new['status']);same('busy',$new['recovery_state']);same('suspended',$new['recovery_policy']);same(false,$new['recovery_retry']);same(60,$new['retry_after_seconds']);same($total,$count());
        check(!isset($poll($new)['credential']));same($old['device_id'],$app->commands->deviceIdentity($old['credential'])['id']);
    };
    $tests['data reset stops waiting after missed heartbeats even with a fresh hint and no new device slot']=function()use($app,$owner,$config,$identity,$register,$poll,$count):void{
        $a=$identity();$hint=hash('sha256',$a['install']);$old=$poll($register($a,$hint));$id=$old['device_id'];$total=$count();
        $app->commands->checkIn($old['credential'],['activity_state'=>'active'],'127.0.0.91');
        $b=$identity($a['account']);$pending=$register($b,$hint);
        $holds=new ControlCenter\RecoveryHolds($app->db,$config,$app->auth,$app->management);
        $allow=function()use($holds,$owner,$pending,$id){
            $preview=$holds->preview($owner,$pending['request_id']);
            return $holds->decide($owner,$pending['request_id'],['action'=>'allow','confirm'=>true,'device_id'=>$id,'expected_revision'=>$preview['expected_revision']]);
        };
        problem(409,$allow);same(false,$poll($pending)['recovery_retry']);
        $app->db->query('UPDATE devices SET last_seen_at=DATE_SUB(UTC_TIMESTAMP(),INTERVAL 60 SECOND) WHERE id=?',[$id]);
        same('offline',$app->management->device($owner,$id)['presence']);
        same(true,$poll($pending)['recovery_retry']);
        $app->commands->checkIn($old['credential'],['activity_state'=>'active'],'127.0.0.91');
        same(false,$poll($pending)['recovery_retry']);problem(409,$allow);
        $app->db->query('UPDATE devices SET last_seen_at=DATE_SUB(UTC_TIMESTAMP(),INTERVAL 61 SECOND) WHERE id=?',[$id]);
        same('awaiting_signed_retry',$allow()['state']);
        $new=$poll($register($b,$hint));same($id,$new['device_id']);same($total,$count());
        same('offline',$app->management->device($owner,$id)['presence']);
        problem(401,fn()=> $app->commands->deviceIdentity($old['credential']));
        $app->commands->checkIn($new['credential'],['activity_state'=>'active'],'127.0.0.91');
        same('online',$app->management->device($owner,$id)['presence']);
    };
    $tests['simultaneous reset claims cannot rotate the same device twice or create duplicates']=function()use($app,$identity,$body,$register,$poll,$quiet,$count,$fixture):void{
        $a=$identity();$hint=hash('sha256',$a['install']);$old=$poll($register($a,$hint));$quiet($old['device_id']);$total=$count();
        $first=$identity($a['account']);$second=$identity($a['account']);
        // Worker processes read the HTTP fixture's actual random-port origin;
        // the in-process test Config intentionally retains its original origin.
        $audience=(new ControlCenter\Config($fixture))->origin();
        $results=concurrentOperations($fixture,['operation'=>'recovery-register','bodies'=>[$body($first,$hint,'com.arvio.tv.test',null,$audience),$body($second,$hint,'com.arvio.tv.test',null,$audience)]]);
        same([200,200],array_column($results,'status'));
        $states=array_column($results,'enrollment_status');sort($states);same(['approved','pending'],$states);
        same($total,$count());same(1,(int)$app->db->query('SELECT COUNT(*) FROM device_credentials WHERE device_id=? AND revoked_at IS NULL',[$old['device_id']])->fetchColumn());
    };
    $tests['recovery uses the same slot even at allocation capacity']=function()use($app,$identity,$register,$poll,$quiet,$count,&$tenant):void{
        $a=$identity();$hint=hash('sha256',$a['install']);$old=$poll($register($a,$hint));$quiet($old['device_id']);
        $used=(int)$app->db->query("SELECT COUNT(*) FROM devices WHERE tenant_id=? AND policy!='removed'",[$tenant['id']])->fetchColumn();
        $app->db->query('UPDATE tenants SET device_limit=? WHERE id=?',[$used,$tenant['id']]);$total=$count();
        try{same($old['device_id'],$poll($register($identity($a['account']),$hint))['device_id']);same($total,$count());}
        finally{$app->db->query('UPDATE tenants SET device_limit=100 WHERE id=?',[$tenant['id']]);}
    };
    $tests['owner-unassigned recovery preserves owner assignment and former reseller denial']=function()use($app,$owner,$identity,$register,$poll,$quiet,&$actor):void{
        $a=$identity();$hint=hash('sha256',$a['install']);$old=$poll($register($a,$hint));
        $retained=$app->management->detachReseller($owner,$old['device_id']);$quiet($old['device_id']);
        $new=$poll($register($identity($a['account']),$hint));same($old['device_id'],$new['device_id']);
        $after=$app->management->device($owner,$new['device_id']);same($retained['tenant_id'],$after['tenant_id']);same($retained['customer_id'],$after['customer_id']);same(true,$after['reseller_detached']);
        problem(404,fn()=> $app->management->device($actor,$new['device_id']));
    };
    $tests['busy reinstall recovers automatically after quiet period with fresh proof']=function()use($app,$identity,$register,$poll,$quiet,$count):void{
        $a=$identity();$hint=hash('sha256',$a['install']);$old=$poll($register($a,$hint));$b=$identity($a['account']);
        $pending=$register($b,$hint);same('busy',$pending['recovery_state']);$quiet($old['device_id']);$total=$count();
        $new=$poll($register($b,$hint));same($old['device_id'],$new['device_id']);same($total,$count());
    };
    $tests['removed records stay removed with no new credential or duplicate']=function()use($app,$owner,$identity,$register,$poll,$quiet,$count):void{
        $a=$identity();$hint=hash('sha256',$a['install']);$old=$poll($register($a,$hint));$app->management->updateDevice($owner,$old['device_id'],['policy'=>'removed']);$quiet($old['device_id']);$total=$count();
        $new=$register($identity($a['account']),$hint);same('pending',$new['status']);same('removed',$new['recovery_policy']);same(false,$new['recovery_retry']);
        check(!isset($poll($new)['credential']));same($total,$count());same('removed',$app->db->one('SELECT policy FROM devices WHERE id=?',[$old['device_id']])['policy']);
    };
    $tests['duplicate hints are held outside device list instead of selecting first record']=function()use($app,$owner,$window,$identity,$register,$poll,$quiet,$count):void{
        $a=$identity();$hint=hash('sha256',$a['install']);$old=$poll($register($a,$hint));
        $window->setRecovery($owner,['enabled'=>false]);$second=$poll($register($identity($a['account']),$hint));$window->setRecovery($owner,['enabled'=>true]);
        $quiet($old['device_id']);$quiet($second['device_id']);$total=$count();
        $pending=$register($identity($a['account']),$hint);same('pending',$pending['status']);same('ambiguous',$pending['recovery_state']);same($total,$count());
    };
    $tests['different known hints allow two real TVs on one account']=function()use($identity,$register,$poll,$count):void{
        $a=$identity();$first=$poll($register($a,hash('sha256','first-'.$a['install'])));$total=$count();
        $second=$poll($register($identity($a['account']),hash('sha256','second-'.$a['install'])));
        check($first['device_id']!==$second['device_id']);same($total+1,$count());
    };
    $tests['conservative legacy mode does not guess continuity from account or model']=function()use($identity,$legacyRegister,$poll,$count):void{
        $register=$legacyRegister;
        $a=$identity();$poll($register($a));$total=$count();
        $pending=$register($identity($a['account']),hash('sha256','new-hint'));same('pending',$pending['status']);same('unidentified',$pending['recovery_state']);same($total,$count());
    };
    $tests['legacy TV plus two additional TVs enroll automatically for standalone and branded packages']=function()use($app,$config,$owner,$identity,$body,$poll,$count,&$actor):void{
        $asset=$app->appBrands->upload($actor,['image'=>'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jSuoAAAAASUVORK5CYII=']);
        $brand=$app->appBrands->save($actor,['name'=>'TEST Recovery TV','loading_asset'=>$asset['id'],'logo_asset'=>$asset['id'],'icon_asset'=>$asset['id']]);
        $build=ControlCenter\Database::id();$revision=(int)$brand['version'];
        $app->db->query('INSERT INTO app_brand_builds (id,brand_id,brand_version,app_version,manifest,requested_by,build_channel) VALUES (?,?,?,?,?,?,?)',[$build,$brand['id'],$revision,'2.0.131',json_encode(['app_version'=>'2.0.131','app_version_code'=>447]),$owner['id'],'testing']);
        (new ControlCenter\BrandArtifacts($app->db,new ControlCenter\Secrets($config),$config))->recordVerified($build,['channel'=>'testing','package_name'=>$brand['package_name'].'.test','version_name'=>'2.0.131.'.$revision.'-test','version_code'=>44700000+$revision,'trial_protocol'=>1,'signer_sha256'=>'3273d0b0294a689565ab4b0c8ef7e1887e2ca680240718f5521628b5c46328b7','apk_sha256'=>str_repeat('a',64),'artifact_url'=>'https://github.com/derangedchief-crypto/ARVIO/releases/download/brand-'.$brand['id'].'-testing/Brand-synthetic.apk']);
        foreach(['com.arvio.tv.beta',$brand['package_name'].'.test'] as $package){
            $register=fn($id,$hint=null)=>$app->enrollment->register($body($id,$hint,$package),'127.0.0.91');
            $a=$identity();$old=$poll($register($a));$before=$app->db->one('SELECT * FROM devices WHERE id=?',[$old['device_id']]);$total=$count();
            $b=$identity($a['account']);$hint=hash('sha256',$b['install']);$second=$poll($register($b,$hint));
            $third=$poll($register($identity($a['account']),hash('sha256','third-'.$a['install'])));
            same('approved',$second['status']);same('approved',$third['status']);same($total+2,$count());
            same(3,count(array_unique([$old['device_id'],$second['device_id'],$third['device_id']])));
            same($before,$app->db->one('SELECT * FROM devices WHERE id=?',[$old['device_id']]));
            same($old['device_id'],$app->commands->deviceIdentity($old['credential'])['id']);
            same($second['device_id'],$poll($register($b,$hint))['device_id']);same($total+2,$count());
            foreach([$old,$second,$third] as $r)same('active',$app->commands->checkIn($r['credential'],[],'127.0.0.91')['policy']);
        }
    };
    $tests['pre-upgrade unidentified holds reevaluate with fresh proof and keep original TV']=function()use($app,$identity,$legacyRegister,$register,$poll,$count):void{
        $a=$identity();$old=$poll($register($a));$b=$identity($a['account']);$hint=hash('sha256',$b['install']);
        $held=$legacyRegister($b,$hint);same('unidentified',$held['recovery_state']);$total=$count();
        $new=$poll($register($b,$hint));same('approved',$new['status']);check($new['device_id']!==$old['device_id']);same($total+1,$count());
        same('active',$app->commands->checkIn($new['credential'],[],'127.0.0.91')['policy']);
        same($old['device_id'],$app->commands->deviceIdentity($old['credential'])['id']);
    };
    $tests['legacy restricted identity cannot escape policy by claiming a different new hint']=function()use($app,$owner,$identity,$register,$poll,$count):void{
        foreach(['suspended','blocked','removed'] as $policy){
            $a=$identity();$old=$poll($register($a));$app->management->updateDevice($owner,$old['device_id'],['policy'=>$policy]);$total=$count();
            $new=$register($identity($a['account']),hash('sha256','new-'.$a['install']));same('pending',$new['status']);same('unidentified',$new['recovery_state']);same($total,$count());
        }
    };
    $tests['successful additional enrollment retires only older duplicate holds and preserves other TVs']=function()use($app,$identity,$legacyRegister,$register,$poll,$count):void{
        $a=$identity();$old=$poll($register($a));$hint=hash('sha256','duplicate-'.$a['install']);
        $stale=$legacyRegister($identity($a['account']),$hint);
        $other=$legacyRegister($identity($a['account']),hash('sha256','other-'.$a['install']));
        $total=$count();$new=$poll($register($identity($a['account']),$hint));same('approved',$new['status']);same($total+1,$count());
        same('rejected',$poll($stale)['status']);same('pending',$poll($other)['status']);
        same($old['device_id'],$app->commands->deviceIdentity($old['credential'])['id']);
    };
    $tests['additional admission respects allocation and never displaces a legacy TV']=function()use($app,$identity,$register,$legacyRegister,$poll,$count,&$tenant):void{
        $a=$identity();$old=$poll($register($a));$b=$identity($a['account']);$hint=hash('sha256',$b['install']);$legacyRegister($b,$hint);
        $used=(int)$app->db->query("SELECT COUNT(*) FROM devices WHERE tenant_id=? AND policy!='removed'",[$tenant['id']])->fetchColumn();
        $app->db->query('UPDATE tenants SET device_limit=? WHERE id=?',[$used,$tenant['id']]);$total=$count();
        try{$pending=$register($b,$hint);same('pending',$pending['status']);same(true,$pending['recovery_retry']);same($total,$count());same($old['device_id'],$app->commands->deviceIdentity($old['credential'])['id']);}
        finally{$app->db->query('UPDATE tenants SET device_limit=100 WHERE id=?',[$tenant['id']]);}
        same('approved',$poll($register($b,$hint))['status']);same($total+1,$count());
    };
    $tests['reseller recovery allow is scoped revision checked and reuses selected device after fresh proof']=function()use($app,$config,$owner,$other,$identity,$legacyRegister,$register,$poll,$quiet,$count,&$actor):void{
        $holds=new ControlCenter\RecoveryHolds($app->db,$config,$app->auth,$app->management);
        $a=$identity();$old=$poll($register($a));$b=$identity($a['account']);$hint=hash('sha256',$b['install']);$pending=$legacyRegister($b,$hint);$quiet($old['device_id']);$total=$count();
        check(in_array($pending['request_id'],array_column($holds->listing($actor,[])['items'],'id'),true));
        problem(404,fn()=> $holds->preview($other,$pending['request_id']));
        $p=$holds->preview($actor,$pending['request_id']);check(!isset($p['devices'][0]['hint_hash']));
        $input=['action'=>'allow','device_id'=>$old['device_id'],'confirm'=>true,'expected_revision'=>$p['expected_revision']];
        problem(404,fn()=> $holds->decide($other,$pending['request_id'],$input));
        problem(409,fn()=> $holds->decide($actor,$pending['request_id'],array_replace($input,['expected_revision'=>str_repeat('0',64)])));
        same('awaiting_signed_retry',$holds->decide($actor,$pending['request_id'],$input)['state']);same($total,$count());
        // Approval is an association, not credential delivery or a claim of completion.
        same('pending',$poll($pending)['status']);same($old['device_id'],$app->commands->deviceIdentity($old['credential'])['id']);
        $reconnected=$poll($register($b,$hint));same($old['device_id'],$reconnected['device_id']);same($total,$count());
        same('active',$app->commands->checkIn($reconnected['credential'],[],'127.0.0.91')['policy']);
    };
    $tests['reseller rejection does not revoke an existing device and cannot be undone by repeated registration']=function()use($app,$config,$identity,$legacyRegister,$register,$poll,&$actor):void{
        $holds=new ControlCenter\RecoveryHolds($app->db,$config,$app->auth,$app->management);
        $a=$identity();$old=$poll($register($a));$b=$identity($a['account']);$hint=hash('sha256',$b['install']);$pending=$legacyRegister($b,$hint);
        $p=$holds->preview($actor,$pending['request_id']);same('rejected',$holds->decide($actor,$pending['request_id'],['action'=>'reject','confirm'=>true,'expected_revision'=>$p['expected_revision']])['state']);
        same('rejected',$register($b,$hint)['status']);same($old['device_id'],$app->commands->deviceIdentity($old['credential'])['id']);
    };
    $tests['reseller allow refuses busy blocked foreign target and expired requests']=function()use($app,$config,$owner,$identity,$legacyRegister,$register,$poll,$quiet,&$actor):void{
        $holds=new ControlCenter\RecoveryHolds($app->db,$config,$app->auth,$app->management);
        $a=$identity();$old=$poll($register($a));$b=$identity($a['account']);$pending=$legacyRegister($b,hash('sha256',$b['install']));
        $decide=function($target=null)use($holds,&$actor,$pending,$old){$p=$holds->preview($actor,$pending['request_id']);return $holds->decide($actor,$pending['request_id'],['action'=>'allow','confirm'=>true,'device_id'=>$target??$old['device_id'],'expected_revision'=>$p['expected_revision']]);};
        $app->commands->checkIn($old['credential'],[],'127.0.0.91');problem(409,fn()=> $decide());$quiet($old['device_id']);
        problem(409,fn()=> $decide(str_repeat('a',32)));
        $app->management->updateDevice($owner,$old['device_id'],['policy'=>'blocked']);problem(409,fn()=> $decide());
        check(in_array($old['device_id'],array_column($holds->listing($actor,[])['restricted_devices'],'id'),true));
        $app->management->updateDevice($owner,$old['device_id'],['policy'=>'active']);
        $app->db->query('UPDATE enrollment_requests SET poll_expires_at=DATE_SUB(UTC_TIMESTAMP(),INTERVAL 1 SECOND) WHERE id=?',[$pending['request_id']]);problem(409,fn()=> $decide());
    };
    $tests['owner can restore a removed record through recovery without reviving credentials or creating a duplicate']=function()use($app,$config,$owner,$identity,$legacyRegister,$register,$poll,$quiet,$count,&$actor,&$tenant):void{
        $holds=new ControlCenter\RecoveryHolds($app->db,$config,$app->auth,$app->management);
        $a=$identity();$old=$poll($register($a));$quiet($old['device_id']);
        $app->management->updateDevice($owner,$old['device_id'],['policy'=>'removed']);
        $b=$identity($a['account']);$hint=hash('sha256',$b['install']);$pending=$legacyRegister($b,$hint);$total=$count();
        $waitingBucket=(new ControlCenter\Secrets($config))->mac('enrollment-register-continuation:'.$pending['request_id']);
        $app->db->query('INSERT INTO rate_limits (bucket,attempts,expires_at) VALUES (?,20,DATE_ADD(UTC_TIMESTAMP(),INTERVAL 1 HOUR)) ON DUPLICATE KEY UPDATE attempts=20',[$waitingBucket]);
        problem(429,fn()=> $legacyRegister($b,$hint));
        $preview=$holds->preview($owner,$pending['request_id']);
        $input=['action'=>'restore_allow','device_id'=>$old['device_id'],'confirm'=>true,'expected_revision'=>$preview['expected_revision']];
        problem(403,fn()=> $holds->decide($actor,$pending['request_id'],$input));
        problem(409,fn()=> $holds->decide($owner,$pending['request_id'],array_replace($input,['action'=>'allow'])));
        problem(409,fn()=> $holds->decide($owner,$pending['request_id'],array_replace($input,['expected_revision'=>str_repeat('0',64)])));
        $used=(int)$app->db->query("SELECT COUNT(*) FROM devices WHERE tenant_id=? AND policy!='removed'",[$tenant['id']])->fetchColumn();
        $app->db->query('UPDATE tenants SET device_limit=? WHERE id=?',[$used,$tenant['id']]);
        try{problem(409,fn()=> $holds->decide($owner,$pending['request_id'],$input));}
        finally{$app->db->query('UPDATE tenants SET device_limit=100 WHERE id=?',[$tenant['id']]);}
        same('removed',$app->db->one('SELECT policy FROM devices WHERE id=?',[$old['device_id']])['policy']);
        same('awaiting_signed_retry',$holds->decide($owner,$pending['request_id'],$input)['state']);
        same($total,$count());same('pending',$poll($pending)['status']);
        problem(401,fn()=> $app->commands->deviceIdentity($old['credential']));
        check($app->db->one("SELECT id FROM audit_events WHERE action='device.restored_for_recovery' AND resource_id=?",[$old['device_id']])!==null);
        $bucket=(new ControlCenter\Secrets($config))->mac('enrollment-register-account:'.$b['account']);
        $app->db->query('UPDATE rate_limits SET attempts=99 WHERE bucket=?',[$bucket]);
        problem(429,fn()=> $register($identity($b['account']),$hint));
        $ipBucket=(new ControlCenter\Secrets($config))->mac('enrollment-register-ip:127.0.0.91');
        $app->db->query('UPDATE rate_limits SET attempts=120 WHERE bucket=?',[$ipBucket]);
        try{$delivery=$register($b,$hint);$new=$poll($delivery);}
        finally{$app->db->query('UPDATE rate_limits SET attempts=0 WHERE bucket=?',[$ipBucket]);}
        same('approved',$new['status']);same($old['device_id'],$new['device_id']);same($total,$count());
        $stage=function()use($holds,$owner,$delivery){foreach($holds->listing($owner,[])['recent_recoveries'] as $r)if($r['id']===$delivery['request_id'])return $r['connection_stage'];return null;};
        same('awaiting_delivery',$stage());
        $app->enrollment->poll(['request_id'=>$delivery['request_id'],'poll_token'=>$delivery['poll_token']],'127.0.0.91',true);
        same('awaiting_checkin',$stage());
        same('active',$app->commands->checkIn($new['credential'],[],'127.0.0.91')['policy']);
        same('connected',$stage());
        $continuation=(new ControlCenter\Secrets($config))->mac('enrollment-register-approved-continuation:'.$delivery['request_id']);
        $app->db->query('UPDATE rate_limits SET attempts=20 WHERE bucket=?',[$continuation]);
        problem(429,fn()=> $register($b,$hint));
    };
    $tests['recovery preview identifies incompatible known hints without exposing them']=function()use($app,$config,$owner,$identity,$legacyRegister,$register,$poll,$quiet):void{
        $holds=new ControlCenter\RecoveryHolds($app->db,$config,$app->auth,$app->management);
        $a=$identity();$old=$poll($register($a));$quiet($old['device_id']);
        $b=$identity($a['account']);$pending=$legacyRegister($b,hash('sha256',$b['install']));
        $known=hash('sha256','existing-phone-'.$a['install']);
        openssl_sign(ControlCenter\DeviceRecovery::hintSigningText($old['device_id'],'com.arvio.tv.test',$known),$signature,$a['private'],OPENSSL_ALGO_SHA256);
        $app->commands->checkIn($old['credential'],['recovery_hint'=>$known,'recovery_signature'=>base64_encode($signature)],'127.0.0.91');
        $p=$holds->preview($owner,$pending['request_id']);
        same(true,$p['devices'][0]['hint_conflicts']);same(false,$p['devices'][0]['hint_matches']);
        check(!isset($p['devices'][0]['hint_hash']));
        $quiet($old['device_id']);
        $p=$holds->preview($owner,$pending['request_id']);
        problem(409,fn()=> $holds->decide($owner,$pending['request_id'],['action'=>'allow','device_id'=>$old['device_id'],'expected_revision'=>$p['expected_revision'],'confirm'=>true]));
    };
    $tests['recovery hints are bound into the new enrollment signature']=function()use($app,$identity,$body,$count):void{
        $request=$body($identity(),str_repeat('a',64));$request['recovery_hint']=str_repeat('b',64);$total=$count();
        problem(403,fn()=> $app->enrollment->register($request,'127.0.0.91'));same($total,$count());
    };
    $tests['owner can review a unique legacy reset without credentials or policy bypass; fresh signature completes recovery']=function()use($app,$config,$owner,$other,$identity,$legacyRegister,$poll,$quiet,$count):void{
        $register=$legacyRegister;
        $recovery=new ControlCenter\DeviceRecovery($app->db,$config,new ControlCenter\Secrets($config),$app->auth);
        $a=$identity();$old=$poll($register($a));$quiet($old['device_id']);$b=$identity($a['account']);$hint=hash('sha256','owner-reset-'.$a['install']);
        $pending=$register($b,$hint);$id=$pending['request_id'];$total=$count();
        problem(403,fn()=> $recovery->previewLegacy($other,$id));
        $before=$app->db->one('SELECT * FROM devices WHERE id=?',[$old['device_id']]);
        problem(409,fn()=> $app->enrollment->approve($owner,$id,['customer_id'=>$before['customer_id']]));same($total,$count());
        $preview=$recovery->previewLegacy($owner,$id);same($old['device_id'],$preview['device_id']);
        check(!isset($preview['credential'])&&!isset($preview['poll_token'])&&!isset($preview['hint_hash']));
        same($before,$app->db->one('SELECT * FROM devices WHERE id=?',[$old['device_id']]));
        problem(403,fn()=> $recovery->authorizeLegacy($other,$id,['expected_revision'=>$preview['expected_revision'],'confirm'=>true]));
        problem(422,fn()=> $recovery->authorizeLegacy($owner,$id,['expected_revision'=>$preview['expected_revision'],'confirm'=>false]));
        problem(409,fn()=> $recovery->authorizeLegacy($owner,$id,['expected_revision'=>str_repeat('f',64),'confirm'=>true]));
        same('awaiting_signed_retry',$recovery->authorizeLegacy($owner,$id,['expected_revision'=>$preview['expected_revision'],'confirm'=>true])['state']);
        $waiting=$poll($pending);same('pending',$waiting['status']);same('owner_authorized',$waiting['recovery_state']);same(true,$waiting['recovery_retry']);same($before,$app->db->one('SELECT * FROM devices WHERE id=?',[$old['device_id']]));
        same($old['device_id'],$app->commands->deviceIdentity($old['credential'])['id']);
        problem(409,fn()=> $recovery->authorizeLegacy($owner,$id,['expected_revision'=>$preview['expected_revision'],'confirm'=>true]));
        check($app->db->one("SELECT id FROM audit_events WHERE action='device.recovery_owner_authorized' AND resource_id=?",[$old['device_id']])!==null);
        $quiet($old['device_id']);$new=$poll($register($b,$hint));same('approved',$new['status']);same('recovered',$new['recovery_state']);same($old['device_id'],$new['device_id']);same($total,$count());
        problem(401,fn()=> $app->commands->deviceIdentity($old['credential']));same('active',$app->commands->checkIn($new['credential'],[],'127.0.0.91')['policy']);
    };
    $tests['legacy owner review refuses busy restricted stale cross-identity and expired records']=function()use($app,$config,$owner,$identity,$legacyRegister,$poll,$quiet):void{
        $register=$legacyRegister;
        $recovery=new ControlCenter\DeviceRecovery($app->db,$config,new ControlCenter\Secrets($config),$app->auth);
        $a=$identity();$old=$poll($register($a));$b=$identity($a['account']);$pending=$register($b,hash('sha256','guarded-reset-'.$a['install']));$id=$pending['request_id'];
        problem(409,fn()=> $recovery->previewLegacy($owner,$id));$quiet($old['device_id']);$preview=$recovery->previewLegacy($owner,$id);
        foreach(['blocked','suspended','removed'] as $policy){
            $app->db->query('UPDATE devices SET policy=? WHERE id=?',[$policy,$old['device_id']]);
            problem(409,fn()=> $recovery->authorizeLegacy($owner,$id,['expected_revision'=>$preview['expected_revision'],'confirm'=>true]));
        }
        $app->db->query("UPDATE devices SET policy='active' WHERE id=?",[$old['device_id']]);
        $original=$app->db->one('SELECT * FROM enrollment_requests WHERE id=?',[$id]);
        foreach(['panel_customer_id','panel_reseller_id'] as $field){
            $app->db->query("UPDATE enrollment_requests SET $field=? WHERE id=?",['99999999999',$id]);
            problem(409,fn()=> $recovery->previewLegacy($owner,$id));
            $app->db->query("UPDATE enrollment_requests SET $field=? WHERE id=?",[$original[$field],$id]);
        }
        $app->db->query('UPDATE enrollment_requests SET key_fingerprint=? WHERE id=?',[str_repeat('f',64),$id]);
        problem(409,fn()=> $recovery->authorizeLegacy($owner,$id,['expected_revision'=>$preview['expected_revision'],'confirm'=>true]));
        $app->db->query('UPDATE enrollment_requests SET key_fingerprint=?,poll_expires_at=DATE_SUB(UTC_TIMESTAMP(),INTERVAL 1 SECOND) WHERE id=?',[$original['key_fingerprint'],$id]);
        problem(409,fn()=> $recovery->previewLegacy($owner,$id));
        same(null,$app->db->one('SELECT device_id FROM device_recovery_hints WHERE device_id=?',[$old['device_id']]));
    };
    $tests['legacy owner review never guesses between two historical TVs or replaces an existing hint']=function()use($app,$config,$owner,$window,$identity,$legacyRegister,$poll,$quiet,$count):void{
        $register=$legacyRegister;
        $recovery=new ControlCenter\DeviceRecovery($app->db,$config,new ControlCenter\Secrets($config),$app->auth);
        $a=$identity();$first=$poll($register($a));
        $window->setRecovery($owner,['enabled'=>false]);
        try{$second=$poll($register($identity($a['account'])));}
        finally{$window->setRecovery($owner,['enabled'=>true]);}
        $quiet($first['device_id']);$quiet($second['device_id']);$total=$count();
        $pending=$register($identity($a['account']),hash('sha256','ambiguous-owner-legacy'));
        problem(409,fn()=> $recovery->previewLegacy($owner,$pending['request_id']));same($total,$count());
        $a=$identity();$old=$poll($register($a));$quiet($old['device_id']);$b=$identity($a['account']);
        $pending=$register($b,hash('sha256','do-not-replace-legacy'));$review=$recovery->previewLegacy($owner,$pending['request_id']);
        $row=$app->db->one('SELECT * FROM enrollment_requests WHERE id=?',[$pending['request_id']]);
        $app->db->query('INSERT INTO device_recovery_hints (device_id,account_ref,app_package,panel_reseller_id,hint_hash) VALUES (?,?,?,?,?)',[$old['device_id'],$row['account_ref'],$row['app_package'],$row['panel_reseller_id'],str_repeat('e',64)]);
        problem(409,fn()=> $recovery->authorizeLegacy($owner,$pending['request_id'],['expected_revision'=>$review['expected_revision'],'confirm'=>true]));
        same(str_repeat('e',64),$app->db->one('SELECT hint_hash FROM device_recovery_hints WHERE device_id=?',[$old['device_id']])['hint_hash']);
    };
    $tests['same hint cannot transfer another account or reseller record']=function()use($app,$owner,$identity,$body,$register,$poll,$quiet,$count):void{
        $foreignTenant=$app->management->createReseller($owner,['company'=>'Foreign recovery fixture','name'=>'Foreign operator','email'=>'foreign-recovery@example.test','password'=>'Synthetic-Recovery-Password-42!','device_limit'=>10]);
        $app->db->query('INSERT INTO panel_resellers (panel_id,tenant_id,username,linked_by) VALUES (?,?,?,?)',['95552',$foreignTenant['id'],'foreign-recovery-fixture',$owner['id']]);
        $a=$identity();$hint=hash('sha256',$a['install']);$old=$poll($register($a,$hint));$quiet($old['device_id']);
        $foreign=$poll($register($identity(),$hint));check($foreign['device_id']!==$old['device_id']);
        $total=$count();$other=$app->enrollment->register($body($identity($a['account']),$hint,'com.arvio.tv.test','95552'),'127.0.0.91');
        same('pending',$other['status']);same($total,$count());same($a['install'],$app->db->one('SELECT installation_id FROM devices WHERE id=?',[$old['device_id']])['installation_id']);
    };
    $tests['authenticated existing signing key can backfill hint without exposing raw value']=function()use($app,$owner,$identity,$register,$poll):void{
        $a=$identity();$old=$poll($register($a));$hint=hash('sha256','protected-client-hint');
        same(false,$app->management->device($owner,$old['device_id'])['recovery_ready']);
        openssl_sign(ControlCenter\DeviceRecovery::hintSigningText($old['device_id'],'com.arvio.tv.test',$hint),$signature,$a['private'],OPENSSL_ALGO_SHA256);
        $reply=$app->commands->checkIn($old['credential'],['recovery_hint'=>$hint,'recovery_signature'=>base64_encode($signature)],'127.0.0.91');same(1,$reply['device_recovery_version']);
        $row=$app->db->one('SELECT * FROM device_recovery_hints WHERE device_id=?',[$old['device_id']]);check($row!==null&&$row['hint_hash']!==$hint);
        same(true,$app->management->device($owner,$old['device_id'])['recovery_ready']);
        problem(403,fn()=> $app->commands->checkIn($old['credential'],['recovery_hint'=>str_repeat('b',64),'recovery_signature'=>base64_encode($signature)],'127.0.0.91'));
        same($row['hint_hash'],$app->db->one('SELECT hint_hash FROM device_recovery_hints WHERE device_id=?',[$old['device_id']])['hint_hash']);
    };
    $tests['fresh list reset is owner-only global visibility not deletion or logout']=function()use($app,$owner,$other,$window,$identity,$register,$poll,$count,&$actor):void{
        $a=$identity();$connected=$poll($register($a,hash('sha256',$a['install'])));$id=$connected['device_id'];$total=$count();
        $before=$app->db->all('SELECT * FROM devices ORDER BY id');$creds=$app->db->all('SELECT * FROM device_credentials ORDER BY token_hash');
        problem(403,fn()=> $window->reset($other,['scope'=>'all_workspaces','confirm'=>true]));
        problem(422,fn()=> $window->reset($owner,['scope'=>'all_workspaces','confirm'=>false]));
        $state=$window->reset($owner,['scope'=>'all_workspaces','confirm'=>true]);check($state['generation']>0);
        same($before,$app->db->all('SELECT * FROM devices ORDER BY id'));same($creds,$app->db->all('SELECT * FROM device_credentials ORDER BY token_hash'));
        same(0,$app->management->listing($owner,'devices',[])['total']);same(0,$app->management->listing($actor,'devices',[])['total']);
        check($app->management->listing($owner,'devices',['visibility'=>'all'])['total']>0);
        $app->commands->checkIn($connected['credential'],['app_version'=>'after-update'],'127.0.0.91');
        same($total,$count());$visible=$app->management->listing($actor,'devices',[]);same(1,$visible['total']);same($id,$visible['items'][0]['id']);
        same('after-update',$visible['items'][0]['app_version']);problem(404,fn()=> $app->management->device($other,$id));
        same(1,(int)$app->management->overview($actor)['total']);
    };
}
