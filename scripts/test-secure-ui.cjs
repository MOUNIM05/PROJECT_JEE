const { chromium } = require('playwright');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');

const baseURL = process.env.UI_BASE_URL || 'http://127.0.0.1:8888';
if (!['127.0.0.1','localhost','[::1]'].includes(new URL(baseURL).hostname)) throw new Error('Ces tests modifient des donnees : utiliser une instance locale isolee.');
const email = process.env.UI_TEST_EMAIL;
const password = process.env.UI_TEST_PASSWORD;
if (!email || !password) throw new Error('Definir UI_TEST_EMAIL et UI_TEST_PASSWORD pour un administrateur de test. Utiliser un repertoire APP_DATA_DIR isole.');
const output = path.resolve('.run/ui'); fs.mkdirSync(output,{recursive:true});
const browserPath = [process.env.CHROME_PATH,'C:/Program Files/Google/Chrome/Application/chrome.exe','C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe'].filter(Boolean).find(file=>fs.existsSync(file));
const checks=[];
const ok=label=>{checks.push(label);console.log('OK - '+label);};

(async()=>{
  const browser=await chromium.launch({headless:true,...(browserPath?{executablePath:browserPath}:{})});
  const context=await browser.newContext({baseURL,viewport:{width:1440,height:1050},locale:'fr-FR',acceptDownloads:true});
  const page=await context.newPage(); page.setDefaultTimeout(25000);
  const errors=[];page.on('pageerror',error=>errors.push(error.message));
  const suffix=Date.now();const name='Client acceptance '+suffix;const clientEmail=`client-${suffix}@example.test`;
  let customerId;let sourceId;let targetId;let changedPassword=false;let report;
  async function state(ctx=context){const response=await ctx.request.get('/auth/state');assert.equal(response.status(),200);return response.json();}
  async function api(route,method='GET',data,expected=200,ctx=context,key){
    const headers={};if(method!=='GET'){headers['X-CSRF-TOKEN']=(await state(ctx)).csrfToken;headers['Idempotency-Key']=key||crypto.randomUUID();}
    const response=await ctx.request.fetch(route,{method,headers,...(data===undefined?{}:{data})});
    assert.equal(response.status(),expected,`${method} ${route}: ${response.status()} ${await response.text()}`);
    return response.status()===204?null:response.json();
  }
  async function idle(){await page.locator('#view[aria-busy="false"]').waitFor();}
  async function nav(label){await page.getByRole('navigation').getByRole('link',{name:label}).click();}
  async function submit(){await page.locator('[form="edit-form"][type="submit"]').click();}
  async function closed(){await page.locator('#modal').waitFor({state:'hidden'});await idle();}
  async function login(target,user,pass){await target.locator('#auth-email').fill(user);await target.locator('#auth-password').fill(pass);await target.getByRole('button',{name:'Se connecter',exact:true}).click();await target.locator('#auth-screen').waitFor({state:'hidden'});await target.locator('#view[aria-busy="false"]').waitFor();}
  async function operation(value,type='credit'){
    await page.getByRole('button',{name:'Nouvelle opération',exact:true}).click();await page.locator('#operation-account').selectOption(sourceId);
    await page.locator(`input[name=operationType][value=${type}]`).check();await page.locator('#operation-amount').fill(value);await page.locator('#operation-description').fill('Acceptance guichet');await submit();
  }
  async function createAccount(type){
    await page.getByRole('button',{name:'Nouveau compte',exact:true}).click();await page.locator('#account-customer').selectOption(String(customerId));await page.locator('#account-type').selectOption(type);
    const response=page.waitForResponse(r=>new URL(r.url()).pathname==='/accounts'&&r.request().method()==='POST');await submit();const item=await(await response).json();assert.ok(item.id);await closed();return item.id;
  }
  try {
    await page.goto('/');
    await page.locator('#auth-email').waitFor();
    if(process.argv.includes('--persistence')){
      await login(page,email,password+'-changed');
      const saved=JSON.parse(fs.readFileSync(path.join(output,'persistence.json'),'utf8'));
      const clients=await api('/customers?includeArchived=true');assert.ok(clients.find(c=>c.id===saved.customerId&&c.archivedAt));
      ok('le client archive existe toujours apres redemarrage');
      const all=await api('/accounts?includeClosed=true');assert.ok(all.find(a=>a.id===saved.sourceId&&a.closedAt));assert.ok(all.find(a=>a.id===saved.targetId&&a.closedAt));
      ok('les deux comptes clotures sont conserves apres redemarrage');
      const history=await api(`/accounts/${saved.sourceId}/operations?size=100`);assert.equal(history.length,saved.operationCount);assert.ok(history.some(op=>op.reference===saved.reference));
      ok('les montants, references et auteurs du journal sont conserves apres redemarrage');
      assert.equal((await state()).user.email,email);assert.ok((await api('/auth/audit')).length>0);
      ok('identite, nouveau mot de passe et journal de securite conserves');
      fs.writeFileSync(path.join(output,'persistence-results.json'),JSON.stringify({passed:checks.length,checks,time:new Date().toISOString()},null,2));return;
    }
    assert.equal((await context.request.get('/customers')).status(),401);
    const direct=await context.request.get('http://127.0.0.1:8081/customers');assert.equal(direct.status(),401);
    ok('les API exigent une authentification, meme sur les ports directs');
    if((await state()).needsSetup){
      assert.equal(process.env.UI_ALLOW_SETUP,'true','Le test ne doit pas prendre possession d’une installation sans autorisation explicite.');
      await page.locator('#auth-name').fill('Administrateur acceptance');await page.locator('#auth-email').fill(email);await page.locator('#auth-password').fill(password);await page.locator('#auth-confirm').fill(password);
      await page.getByRole('button',{name:'Créer mon espace',exact:true}).click();await page.locator('#auth-screen').waitFor({state:'hidden'});await idle();
      ok('creation du premier administrateur via le formulaire, sans identifiants predefinis');
    }else await login(page,email,password);
    // Attendre la propagation de chaque route sans relancer d'ecritures.
    for(let n=0;n<90;n++){
      const a=await context.request.get('/customers');const b=await context.request.get('/accounts');const c=await context.request.get('/chat');
      if(a.status()===200&&b.status()===200&&c.status()===405)break;
      if(n===89)throw new Error('Routes indisponibles apres propagation');await new Promise(resolve=>setTimeout(resolve,1000));
    }
    await page.getByRole('button',{name:'Actualiser les données',exact:true}).click();await idle();assert.equal(await page.locator('#global-error .alert').count(),0);
    assert.equal((await state()).user.role,'ADMIN');assert.equal(await page.locator('text=Mode démo').count(),0);
    await page.screenshot({path:path.join(output,'secure-dashboard-desktop.png'),fullPage:true,animations:'disabled'});
    ok('tableau de bord authentifie sans donnees de demonstration');
    for(const route of ['/openapi/customers','/openapi/bank','/openapi/agent']) assert.ok((await api(route)).openapi);
    ok('les trois schemas OpenAPI sont accessibles via la session protegee');

    await nav('Clients');await page.getByRole('button',{name:'Ajouter un client',exact:true}).first().click();await page.locator('#customer-name').fill(name);await page.locator('#customer-email').fill(clientEmail);
    const createdResponse=page.waitForResponse(r=>new URL(r.url()).pathname==='/customers'&&r.request().method()==='POST');await submit();customerId=(await(await createdResponse).json()).id;assert.ok(customerId);await closed();
    await page.getByRole('button',{name:`Modifier ${name}`,exact:true}).click();await page.locator('#customer-name').fill(name+' modifie');await submit();await closed();await page.locator('#search').fill(clientEmail);assert.equal(await page.locator('.data-table tbody tr').count(),1);await page.locator('#search').fill('');
    ok('creation, modification et recherche de client sur les vraies API');
    await nav('Comptes');sourceId=await createAccount('CURRENT');targetId=await createAccount('SAVING');
    await page.getByRole('button',{name:`Détails du compte ${sourceId}`,exact:true}).click();await page.getByText('Propriétaire confirmé',{exact:true}).waitFor();await page.getByRole('button',{name:'Fermer',exact:true}).last().click();
    ok('creation de deux comptes et verification du proprietaire via les services proteges');
    await nav('Opérations');await operation('100,25');await closed();await operation('10,25','debit');await closed();assert.equal((await api(`/accounts/${sourceId}/balance`)).balance,90);
    ok('credit et debit avec montant exact et libelle');
    const key=crypto.randomUUID();const a=await api(`/accounts/${sourceId}/credit`,'POST',{amount:'0.10',description:'Idempotence'},200,context,key);const b=await api(`/accounts/${sourceId}/credit`,'POST',{amount:'0.10',description:'Idempotence'},200,context,key);assert.equal(a.id,b.id);assert.equal((await api(`/accounts/${sourceId}/balance`)).balance,90.1);await api(`/accounts/${sourceId}/debit`,'POST',{amount:'0.10'});
    ok('une relance avec la meme cle ne cree pas de double ecriture');
    await page.getByRole('button',{name:'Virement',exact:true}).click();await page.locator('#transfer-source').selectOption(sourceId);await page.locator('#transfer-target').selectOption(targetId);await page.locator('#transfer-amount').fill('25,50');await page.locator('#transfer-description').fill('Epargne acceptance');await submit();await closed();
    assert.equal((await api(`/accounts/${sourceId}/balance`)).balance,64.5);assert.equal((await api(`/accounts/${targetId}/balance`)).balance,25.5);
    ok('virement interne atomique entre les deux comptes');
    await operation('1000','debit');await page.waitForFunction(()=>document.querySelector('.modal-error')?.textContent.includes('insuffisant'));await page.getByRole('button',{name:'Annuler',exact:true}).click();
    await operation('0.001');await page.getByText('Saisissez un montant positif, avec deux décimales maximum.',{exact:true}).waitFor();await page.getByRole('button',{name:'Annuler',exact:true}).click();
    ok('validation des montants et refus du solde insuffisant');
    await page.getByRole('button',{name:'Actualiser les données',exact:true}).click();await idle();await page.locator('#operation-filter').selectOption(sourceId);await page.waitForFunction(()=>!document.querySelector('#view .loading-inline'));
    const downloadPromise=page.waitForEvent('download');await page.getByRole('button',{name:'Exporter',exact:true}).click();const download=await downloadPromise;const csvPath=path.join(output,'secure-operations.csv');await download.saveAs(csvPath);const csv=fs.readFileSync(csvPath,'utf8');assert.ok(csv.includes(sourceId)&&csv.includes(email)&&csv.includes('Reference'));
    ok('historique et export CSV avec references et auteurs');
    await page.getByRole('button',{name:'Ouvrir l’assistant',exact:false}).first().click();await page.locator('#chat-account').selectOption(sourceId);await page.getByRole('button',{name:'Consulter le solde',exact:true}).click();await page.locator('.chat-balance').waitFor();assert.match(await page.locator('.chat-balance').innerText(),/64[,.]50/);await page.getByText('Assistant local · Consultation du solde',{exact:true}).waitFor();await page.screenshot({path:path.join(output,'secure-assistant.png'),fullPage:true,animations:'disabled'});await page.getByRole('button',{name:'Fermer l’assistant',exact:true}).click();
    ok('assistant local connecte au MCP protege et aux donnees enregistrees');

    await nav('Utilisateurs');await page.getByRole('button',{name:'Ajouter un utilisateur',exact:true}).click();await page.locator('#user-name').fill('Lecteur acceptance');await page.locator('#user-email').fill(`reader-${suffix}@example.test`);await page.locator('#user-password').fill(password);await page.locator('#user-role').selectOption('VIEWER');await submit();await closed();
    const viewerContext=await browser.newContext({baseURL,viewport:{width:1440,height:1050}});const viewerPage=await viewerContext.newPage();viewerPage.setDefaultTimeout(25000);await viewerPage.goto('/');await login(viewerPage,`reader-${suffix}@example.test`,password);
    assert.equal(await viewerPage.getByRole('button',{name:'Nouvelle opération',exact:true}).count(),0);assert.equal(await viewerPage.locator('[data-nav="utilisateurs"]:visible').count(),0);
    await api('/customers','POST',{name:'Interdit',email:'forbidden@example.test'},403,viewerContext);await api('/auth/users','GET',undefined,403,viewerContext);
    ok('creation utilisateur et role lecture seule applique dans le navigateur et les API');
    await page.getByRole('button',{name:'Modifier les accès de Lecteur acceptance',exact:true}).click();await page.locator('input[name=enabled]').uncheck();await submit();await closed();await viewerPage.getByRole('button',{name:'Actualiser les données',exact:true}).click();await viewerPage.locator('#auth-email').waitFor();assert.equal(await viewerPage.locator('.shell:visible').count(),0);await viewerContext.close();
    ok('la desactivation ferme immediatement une session deja ouverte');
    await page.getByRole('button',{name:'Modifier les accès de Administrateur acceptance',exact:true}).click();await page.locator('#user-role').selectOption('VIEWER');await submit();await page.waitForFunction(()=>document.querySelector('.modal-error')?.textContent.includes('dernier administrateur'));await page.getByRole('button',{name:'Annuler',exact:true}).click();
    ok('le dernier administrateur actif ne peut pas etre retrograde');
    await nav('Journal d’activité');await page.getByText('Journal des mouvements',{exact:true}).waitFor();assert.ok(await page.getByText('Epargne acceptance',{exact:true}).count()>0);assert.ok((await api('/auth/audit')).some(event=>event.action==='USER_UPDATED'));
    ok('journal financier et journal des acces consultables');

    await nav('Tableau de bord');await page.setViewportSize({width:390,height:844});await page.screenshot({path:path.join(output,'secure-dashboard-mobile.png'),fullPage:true,animations:'disabled'});assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1));await page.getByRole('button',{name:'Ouvrir le menu',exact:true}).click();await nav('Clients');await page.waitForFunction(()=>!document.body.classList.contains('menu-open'),null,{timeout:3000});await page.setViewportSize({width:1440,height:1050});
    ok('interface et navigation utilisables sur telephone');
    for(const id of [sourceId,targetId]){const value=(await api(`/accounts/${id}/balance`)).balance;if(value>0)await api(`/accounts/${id}/debit`,'POST',{amount:value.toFixed(2),description:'Cloture acceptance'});await api(`/accounts/${id}`,'DELETE',undefined,204);}
    await page.getByRole('button',{name:'Actualiser les données',exact:true}).click();await idle();
    const history=await api(`/accounts/${sourceId}/operations?size=100`);assert.ok(history.length>=6);assert.ok(history.every(item=>item.actor===email&&item.reference));
    await nav('Comptes');await page.locator('#account-scope').selectOption('closed');await page.getByRole('button',{name:`Détails du compte ${sourceId}`,exact:true}).click();await page.locator('#detail-history .data-table').waitFor();assert.equal(await page.getByRole('button',{name:'Supprimer',exact:true}).isDisabled(),true);await page.getByRole('button',{name:'Fermer',exact:true}).last().click();
    ok('cloture des comptes sans suppression de leur historique ni de leurs auteurs');
    await nav('Clients');await page.getByRole('button',{name:`Archiver ${name} modifie`,exact:true}).click();await submit();await closed();await page.locator('#client-scope').selectOption('archived');await page.getByRole('button',{name:'Réactiver',exact:true}).click();await idle();await page.locator('#client-scope').selectOption('active');await page.getByRole('button',{name:`Archiver ${name} modifie`,exact:true}).click();await submit();await closed();
    ok('archivage et reactivation des clients sans perte de donnees');
    await page.getByRole('button',{name:'Mon compte',exact:true}).click();await page.locator('#current-password').fill(password);await page.locator('#new-password').fill(password+'-changed');await page.locator('#confirm-password').fill(password+'-changed');await submit();await page.locator('#auth-email').waitFor();changedPassword=true;await login(page,email,password+'-changed');
    ok('changement de mot de passe, fermeture des sessions et reconnexion');
    await page.getByRole('button',{name:'Se déconnecter',exact:true}).click();await page.locator('#auth-email').waitFor();assert.equal((await context.request.get('/customers')).status(),401);await login(page,email,password+'-changed');
    ok('deconnexion effective puis nouvelle connexion');
    assert.deepEqual(errors,[]);
    fs.writeFileSync(path.join(output,'persistence.json'),JSON.stringify({customerId,sourceId,targetId,operationCount:history.length,reference:history[0].reference},null,2));
    report={passed:checks.length,checks,time:new Date().toISOString(),browserErrors:errors};fs.writeFileSync(path.join(output,'secure-results.json'),JSON.stringify(report,null,2));console.log(`${checks.length} verifications navigateur reussies.`);
  }catch(error){await page.screenshot({path:path.join(output,'secure-failure.png'),fullPage:true,animations:'disabled'}).catch(()=>{});throw error;}
  finally{await browser.close();}
})().catch(error=>{console.error(error);process.exitCode=1;});
