/* Tests navigateur sur les vrais services, en mode demo. npm install puis npm run test:ui.
 * Les clients/comptes crees par ce scenario sont nettoyes, sans toucher aux donnees existantes.
 * CHROME_PATH et UI_BASE_URL permettent de choisir le navigateur et l'adresse.
 */
const { chromium } = require('playwright');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const baseURL = process.env.UI_BASE_URL || 'http://127.0.0.1:8888';
const candidates = [process.env.CHROME_PATH, 'C:/Program Files/Google/Chrome/Application/chrome.exe', 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe'].filter(Boolean);
const executablePath = candidates.find(candidate => fs.existsSync(candidate));
const output = path.resolve('.run/ui');
fs.mkdirSync(output, { recursive: true });
const checks = [];
const check = label => { checks.push(label); console.log('OK - ' + label); };

(async () => {
  const browser = await chromium.launch({ headless: true, ...(executablePath ? { executablePath } : {}) });
  const context = await browser.newContext({ baseURL, viewport: { width: 1440, height: 1050 }, locale: 'fr-FR', acceptDownloads: true });
  const page = await context.newPage();
  page.setDefaultTimeout(20000);
  const errors = [];
  page.on('pageerror', error => errors.push(error.message));
  let customerId;
  let accountId;
  let balance = 0;
  const suffix = Date.now();
  const name = 'Nadia UI ' + suffix;
  const email = `ui-${suffix}@example.test`;
  async function json(url, options) {
    const response = await context.request.fetch(url, options);
    if (!response.ok()) throw new Error(`${url}: HTTP ${response.status()} ${await response.text()}`);
    return response.status() === 204 ? null : response.json();
  }
  async function idle() { await page.locator('#view[aria-busy="false"]').waitFor(); }
  async function nav(label) { await page.getByRole('navigation').getByRole('link', { name: label }).click(); }
  async function submit() { await page.locator('[form="edit-form"][type="submit"]').click(); }
  async function closed() { await page.locator('#modal').waitFor({ state: 'hidden' }); await idle(); }
  async function operation(amount, type = 'credit') {
    await page.getByRole('button', { name: 'Nouvelle opération', exact: true }).click();
    await page.locator('#operation-account').selectOption(accountId);
    await page.locator(`input[name="operationType"][value="${type}"]`).check();
    await page.locator('#operation-amount').fill(amount);
    await submit();
  }
  try {
    await page.goto('/');
    await idle();
    await page.getByRole('heading', { name: 'Tableau de bord', exact: true }).waitFor();
    assert.equal(await page.locator('.metric').count(), 4);
    assert.match(await page.locator('.metric').first().innerText(), /MAD/);
    await page.screenshot({ path: path.join(output, 'dashboard-desktop.png'), fullPage: true });
    check('tableau de bord charge avec les donnees reelles et sans erreur JavaScript');

    await nav('Clients');
    await page.getByRole('button', { name: 'Ajouter un client', exact: true }).first().click();
    await page.locator('#customer-name').fill(name);
    await page.locator('#customer-email').fill(email);
    const createCustomer = page.waitForResponse(response => response.url().endsWith('/customers') && response.request().method() === 'POST');
    await submit();
    const created = await (await createCustomer).json();
    customerId = created.id;
    assert.ok(customerId);
    await closed();
    await page.getByText(name, { exact: true }).waitFor();
    check('creation de client depuis le formulaire');

    await page.getByRole('button', { name: `Modifier ${name}`, exact: true }).click();
    await page.locator('#customer-name').fill(name + ' Modifiee');
    await submit(); await closed();
    await page.getByText(name + ' Modifiee', { exact: true }).waitFor();
    await page.locator('#search').fill(email);
    assert.equal(await page.locator('.data-table tbody tr').count(), 1);
    await page.locator('#search').fill('introuvable-' + suffix);
    await page.getByRole('heading', { name: 'Aucun résultat', exact: true }).waitFor();
    await page.locator('#search').fill('');
    check('modification, recherche et resultat vide des clients');

    await page.getByRole('button', { name: 'Ajouter un client', exact: true }).first().click();
    await page.locator('#customer-name').fill('Doublon UI');
    await page.locator('#customer-email').fill(email);
    await submit();
    await page.waitForFunction(() => document.querySelector('.modal-error')?.textContent.length > 0);
    assert.match(await page.locator('.modal-error').innerText(), /email|utilis|existe/i);
    await page.getByRole('button', { name: 'Annuler', exact: true }).click();
    check('erreur de doublon affichee sans fermer le formulaire');

    await nav('Comptes');
    await page.getByRole('button', { name: 'Nouveau compte', exact: true }).click();
    await page.locator('#account-customer').selectOption(String(customerId));
    const createAccount = page.waitForResponse(response => response.url().endsWith('/accounts') && response.request().method() === 'POST');
    await submit();
    accountId = (await (await createAccount).json()).id;
    assert.ok(accountId);
    await closed();
    await page.locator('#customer-filter').selectOption(String(customerId));
    assert.equal(await page.locator('.account-tile').count(), 1);
    await page.getByRole('button', { name: `Détails du compte ${accountId}`, exact: true }).click();
    await page.getByText('Propriétaire confirmé', { exact: true }).waitFor();
    await page.getByRole('button', { name: 'Modifier', exact: true }).click();
    await page.locator('#account-type').selectOption('SAVING');
    await submit(); await closed();
    assert.equal((await json(`/accounts/${accountId}`)).type, 'SAVING');
    check('ouverture, filtre, proprietaire et modification du compte');

    await nav('Opérations');
    await operation('25,50'); await closed(); balance = 25.5;
    await operation('5.25', 'debit'); await closed(); balance = 20.25;
    assert.equal((await json(`/accounts/${accountId}/balance`)).balance, 20.25);
    check('credit et debit depuis la plateforme avec solde exact');

    await operation('1000', 'debit');
    await page.waitForFunction(() => document.querySelector('.modal-error')?.textContent.length > 0);
    assert.match(await page.locator('.modal-error').innerText(), /insuffisant/i);
    assert.equal((await json(`/accounts/${accountId}/operations`)).length, 2);
    await page.getByRole('button', { name: 'Annuler', exact: true }).click();
    check('solde insuffisant refuse et historique inchange');

    await operation('0.001');
    await page.getByText('Saisissez un montant positif, avec deux décimales maximum.', { exact: true }).waitFor();
    await page.getByRole('button', { name: 'Annuler', exact: true }).click();
    check('validation du montant dans le formulaire');

    await page.locator('#operation-filter').selectOption(accountId);
    await page.waitForFunction(() => !document.querySelector('#view .loading-inline'));
    assert.equal(await page.locator('.data-table tbody tr').count(), 2);
    const downloadPromise = page.waitForEvent('download');
    await page.getByRole('button', { name: 'Exporter', exact: true }).click();
    const download = await downloadPromise;
    const csv = path.join(output, 'operations.csv');
    await download.saveAs(csv);
    assert.match(fs.readFileSync(csv, 'utf8'), new RegExp(accountId));
    check('historique filtre et export CSV');

    await page.getByRole('button', { name: 'Ouvrir l’assistant', exact: false }).first().click();
    await page.locator('#chat-account').selectOption(accountId);
    await page.getByRole('button', { name: 'Consulter le solde', exact: true }).click();
    await page.locator('.chat-balance').waitFor();
    assert.match(await page.locator('.chat-balance').last().innerText(), /20[,.]25/);
    await page.getByRole('button', { name: 'Mes clients', exact: true }).click();
    await page.locator('.chat-result').filter({ hasText: name }).waitFor();
    await page.screenshot({ path: path.join(output, 'assistant-desktop.png'), fullPage: true });
    await page.getByRole('button', { name: 'Fermer l’assistant', exact: true }).click();
    check('assistant connecte au vrai MCP et contexte du compte');

    // Aller au-dela de la premiere page sans fabriquer des operations dans l'interface.
    for (let index = 0; index < 9; index++) { await json(`/accounts/${accountId}/credit`, { method: 'POST', data: { amount: '0.01' } }); balance += 0.01; }
    await page.getByRole('button', { name: 'Actualiser les données', exact: true }).click(); await idle();
    await page.waitForFunction(() => !document.querySelector('#view .loading-inline'));
    assert.equal(await page.locator('.data-table tbody tr').count(), 10);
    await page.getByRole('button', { name: 'Page suivante', exact: true }).click();
    await page.waitForFunction(() => !document.querySelector('#view .loading-inline'));
    assert.equal(await page.locator('.data-table tbody tr').count(), 1);
    await page.getByRole('button', { name: 'Page précédente', exact: true }).click();
    await page.waitForFunction(() => !document.querySelector('#view .loading-inline'));
    check('pagination au-dela des dix premieres operations');

    await page.route('**/customers', route => route.abort());
    await page.getByRole('button', { name: 'Actualiser les données', exact: true }).click(); await idle();
    await page.locator('#global-error .alert').waitFor();
    assert.match(await page.locator('#global-error').innerText(), /Clients/);
    await page.unroute('**/customers');
    await page.getByRole('button', { name: 'Actualiser les données', exact: true }).click(); await idle();
    assert.equal(await page.locator('#global-error .alert').count(), 0);
    check('panne du service clients signalee et reprise apres actualisation');

    await nav('Tableau de bord');
    await page.setViewportSize({ width: 390, height: 844 });
    await page.screenshot({ path: path.join(output, 'dashboard-mobile.png'), fullPage: true, animations: 'disabled' });
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1), 'Debordement horizontal sur mobile');
    await page.getByRole('button', { name: 'Ouvrir le menu', exact: true }).click();
    await nav('Clients');
    assert.equal(await page.locator('body.menu-open').count(), 0);
    await page.getByRole('button', { name: 'Ajouter un client', exact: true }).first().click();
    assert.ok(await page.locator('#customer-name').isVisible());
    await page.keyboard.press('Escape');
    await page.locator('#modal').waitFor({ state: 'hidden' });
    check('navigation et formulaire sur mobile, fermeture clavier');

    await page.setViewportSize({ width: 1440, height: 1050 });
    await nav('Comptes');
    await page.locator('#customer-filter').selectOption(String(customerId));
    await page.getByRole('button', { name: `Détails du compte ${accountId}`, exact: true }).click();
    assert.equal(await page.getByRole('button', { name: 'Supprimer', exact: true }).isDisabled(), true);
    await page.getByRole('button', { name: 'Fermer', exact: true }).last().click();
    balance = (await json(`/accounts/${accountId}/balance`)).balance;
    await json(`/accounts/${accountId}/debit`, { method: 'POST', data: { amount: balance.toFixed(2) } }); balance = 0;
    await page.getByRole('button', { name: 'Actualiser les données', exact: true }).click(); await idle();
    await page.getByRole('button', { name: `Détails du compte ${accountId}`, exact: true }).click();
    await page.getByRole('button', { name: 'Supprimer', exact: true }).click();
    await submit(); await closed(); accountId = null;
    await nav('Clients');
    await page.getByRole('button', { name: `Supprimer ${name} Modifiee`, exact: true }).click();
    await submit(); await closed(); customerId = null;
    check('protection du compte non vide et suppression confirmee du compte et du client de test');

    assert.deepEqual(errors, [], 'Erreurs JavaScript dans le navigateur');
    await nav('Tableau de bord');
    await page.waitForFunction(() => document.querySelector('#toasts').children.length === 0);
    await page.screenshot({ path: path.join(output, 'dashboard-desktop.png'), fullPage: true, animations: 'disabled' });
    await page.setViewportSize({ width: 390, height: 844 });
    await page.screenshot({ path: path.join(output, 'dashboard-mobile.png'), fullPage: true, animations: 'disabled' });
    fs.writeFileSync(path.join(output, 'results.json'), JSON.stringify({ passed: checks.length, checks, time: new Date().toISOString(), baseURL, browserErrors: errors }, null, 2));
    console.log(`${checks.length} verifications navigateur reussies.`);
  } catch (error) {
    await page.screenshot({ path: path.join(output, 'failure.png'), fullPage: true }).catch(() => {});
    throw error;
  } finally {
    // Nettoyage limite aux deux ressources creees par ce test, meme en cas d'echec.
    if (accountId) {
      try {
        balance = (await json(`/accounts/${accountId}/balance`)).balance;
        if (balance > 0) await json(`/accounts/${accountId}/debit`, { method: 'POST', data: { amount: balance.toFixed(2) } });
        await json(`/accounts/${accountId}`, { method: 'DELETE' });
      } catch (error) { console.error('Nettoyage du compte : ' + error.message); }
    }
    if (customerId) await json(`/customers/${customerId}`, { method: 'DELETE' }).catch(error => console.error('Nettoyage du client : ' + error.message));
    await browser.close();
  }
})().catch(error => { console.error(error); process.exitCode = 1; });
