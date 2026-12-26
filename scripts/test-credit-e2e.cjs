// Scenario complet sur la pile reelle : Angular (4200), Keycloak, Gateway, microservices, Kafka.
// Seule l'API de Telegram est remplacee par un serveur local (TELEGRAM_API_URL=http://127.0.0.1:8099).
// Lancement : scripts/Test-Credit.ps1, sur des bases isolees.
const { chromium } = require('playwright');
const { execFileSync } = require('node:child_process');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const http = require('node:http');
const path = require('node:path');

const root = path.resolve(__dirname, '..');
const output = path.join(root, '.run', 'e2e');
const accounts = JSON.parse(fs.readFileSync(path.join(root, '.local', 'demo-accounts.json'), 'utf8').replace(/^\uFEFF/, ''));
const APP = 'http://localhost:4200', GATEWAY = 'http://127.0.0.1:8888';
const results = [];
const wait = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
const TELEGRAM_USER = 700100;

async function until(label, check, seconds = 40) {
  const limit = Date.now() + seconds * 1000;
  let last;
  while (Date.now() < limit) {
    try { const value = await check(); if (value) return value; } catch (error) { last = error; }
    await wait(400);
  }
  throw new Error(`Delai depasse : ${label}${last ? ` (${last.message})` : ''}`);
}
async function test(number, title, body) {
  const details = await body();
  results.push({ test: number, title, status: 'REUSSI', details: details ?? null });
  console.log(`TEST ${number} REUSSI - ${title}${details ? ' : ' + details : ''}`);
}

// --- Faux serveur Telegram : memes routes et formats que l'API Bot.
const updates = [], replies = [];
let updateId = 1, polled = 0;
const telegram = http.createServer((request, response) => {
  let body = '';
  request.on('data', (chunk) => (body += chunk));
  request.on('end', () => {
    const url = new URL(request.url, 'http://x');
    let result = true;
    if (url.pathname.endsWith('/getUpdates')) {
      polled++;
      const offset = Number(url.searchParams.get('offset'));
      result = offset < 0 ? updates.slice(-1) : updates.filter((update) => update.update_id >= offset);
    } else if (url.pathname.endsWith('/sendMessage')) replies.push(JSON.parse(body));
    response.setHeader('Content-Type', 'application/json');
    response.end(JSON.stringify({ ok: true, result }));
  });
});
async function say(text, user = TELEGRAM_USER) {
  const before = replies.length;
  updates.push({ update_id: updateId++, message: { from: { id: user }, chat: { id: user, type: 'private' }, text } });
  await until(`reponse Telegram a ${text}`, () => replies.length > before, 20);
  assert.equal(String(replies.at(-1).chat_id), String(user));
  return replies.at(-1).text;
}

const kafka = (args, input) => execFileSync('docker', ['exec', '-i', process.env.KAFKA_CONTAINER || 'ebank-kafka-1', ...args], { input, encoding: 'utf8', stdio: ['pipe', 'pipe', 'pipe'], env: { ...process.env, MSYS_NO_PATHCONV: '1' } });

async function call(token, method, pathname, body, base = GATEWAY) {
  const headers = {};
  if (token) headers.Authorization = `Bearer ${token}`;
  if (body) headers['Content-Type'] = 'application/json';
  const response = await fetch(base + pathname, { method, headers, body: body && JSON.stringify(body) });
  const text = await response.text();
  return { status: response.status, body: text.startsWith('{') || text.startsWith('[') ? JSON.parse(text) : text };
}

class User {
  constructor(name, browser) { this.name = name; this.browser = browser; }
  async login() {
    this.context = await this.browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'fr-FR' });
    this.page = await this.context.newPage();
    this.errors = [];
    this.page.on('pageerror', (error) => this.errors.push(error.message));
    this.page.on('request', (request) => {
      const header = request.headers().authorization;
      if (header && request.url().startsWith(APP + '/api/')) this.token = header.slice(7);
    });
    await this.page.goto(APP);
    await this.page.getByRole('button', { name: 'Se connecter' }).click();
    await this.page.waitForURL(/localhost:8180/);
    if (this.name === 'alice') await this.shot('01-connexion-keycloak');
    await this.page.locator('#username').fill(this.name);
    await this.page.locator('#password').fill(accounts[this.name]);
    await this.page.locator('#kc-login').click();
    await this.page.getByRole('button', { name: 'Se déconnecter' }).waitFor();
    await until(`jeton de ${this.name}`, () => this.token);
  }
  shot(name) { return this.page.screenshot({ path: path.join(output, name + '.png'), fullPage: true }); }
  menu(name) { return this.page.getByRole('navigation', { name: 'Navigation principale' }).getByRole('link', { name }).click(); }
}

(async () => {
  fs.mkdirSync(output, { recursive: true });
  await new Promise((resolve) => telegram.listen(8099, '127.0.0.1', resolve));
  const browser = await chromium.launch({ channel: process.env.UI_BROWSER || 'chrome', headless: true });
  try {
    const alice = new User('alice', browser), bob = new User('bob', browser), advisor = new User('conseiller', browser);
    await until('Gateway', async () => (await call(null, 'GET', '/actuator/health')).status === 200);

    await test(1, "Connexion d'un CLIENT via Keycloak", async () => {
      await alice.login();
      await alice.page.getByRole('heading', { name: 'Mes demandes de crédit' }).waitFor();
      return 'alice arrive dans son espace client';
    });
    await test(2, "Connexion d'un CONSEILLER via Keycloak", async () => {
      await advisor.login();
      await advisor.page.waitForURL(APP + '/conseiller');
      await advisor.page.locator('[data-metric=pending]').waitFor();
      return 'le conseiller arrive sur son tableau de bord';
    });
    await bob.login();
    await until('routes de la Gateway', async () =>
      (await Promise.all(['/credits/my-requests', '/notifications', '/accounts/my-statements'].map((p) => call(alice.token, 'GET', p)))).every((r) => r.status === 200), 90);
    const metrics = async () => (await call(advisor.token, 'GET', '/credits/dashboard')).body;
    const total = async () => (await call(advisor.token, 'GET', '/credits')).body.page.totalElements;
    const before = await metrics();

    let angular, viaTelegram;
    await test(3, 'Depot de credit depuis Angular', async () => {
      await alice.menu('Nouvelle demande');
      await alice.page.locator('#amount').fill('0');
      await alice.page.locator('#months').fill('24');
      await alice.page.getByRole('button', { name: 'Vérifier ma demande' }).click();
      await alice.page.getByText('Saisissez un montant supérieur à 0').waitFor();
      await alice.page.locator('#amount').fill('25 000,50');
      await alice.shot('02-formulaire');
      await alice.page.getByRole('button', { name: 'Vérifier ma demande' }).click();
      assert.equal(await total(), before.pending + before.accepted + before.rejected, 'aucun depot avant confirmation');
      await alice.shot('03-recapitulatif');
      await alice.page.getByRole('button', { name: 'Confirmer ma demande' }).click();
      angular = (await alice.page.locator('.reference').textContent()).trim();
      assert.match(angular, /^CR-[0-9a-f-]{36}$/);
      const stored = (await call(alice.token, 'GET', '/credits/' + angular)).body;
      assert.deepEqual([stored.amount, stored.durationMonths, stored.status, stored.channel, stored.customerId], [25000.5, 24, 'EN_ATTENTE', 'ANGULAR', 1]);
      return angular;
    });

    await until('interrogation par le bot', () => polled > 1, 30);
    await test(4, 'Depot de credit depuis Telegram (API Telegram simulee)', async () => {
      assert.match(await say('/credit'), /associe a aucun client/);
      await alice.menu('Telegram');
      await alice.page.getByRole('button', { name: 'Générer un code' }).click();
      const command = (await alice.page.locator('.code').textContent()).trim();
      assert.match(await say('/lier AAAAAAAAAA'), /invalide/);
      assert.match(await say(command), /est associe/);
      assert.match(await say(command, 700200), /invalide/, 'code a usage unique');
      await alice.page.getByRole('button', { name: "J'ai envoyé le message" }).click();
      await alice.page.getByText('Compte Telegram associé').waitFor();
      await alice.shot('04-telegram');
      await say('/credit'); await say('8000');
      assert.match(await say('12'), /8000 MAD[\s\S]*12 mois/);
      const answer = await say('OUI');
      viaTelegram = answer.match(/CR-[0-9a-f-]{36}/)[0];
      const stored = (await call(alice.token, 'GET', '/credits/' + viaTelegram)).body;
      assert.deepEqual([stored.amount, stored.durationMonths, stored.channel, stored.customerId], [8000, 12, 'TELEGRAM', 1]);
      return viaTelegram;
    });
    await test(11, 'Conversation Telegram interrompue avant confirmation', async () => {
      const count = await total();
      await say('/credit'); await say('5000'); await say('6'); await say('/annuler');
      await say('/credit'); await say('5000'); await say('6'); await say('NON');
      await say('/credit'); await say('5000'); await say('6'); // abandon sans reponse
      await wait(1500);
      assert.equal(await total(), count);
      return `${count} demandes avant et apres`;
    });

    const card = (reference) => advisor.page.locator(`[data-reference="${reference}"]`);
    await test(5, "Affichage des deux demandes dans l'espace conseiller", async () => {
      await advisor.page.reload();
      await card(angular).getByText('Angular', { exact: true }).waitFor();
      await card(viaTelegram).getByText('Telegram', { exact: true }).waitFor();
      await advisor.shot('05-conseiller-avant');
    });
    const pending = await metrics();
    await test(6, "Acceptation et refus d'une demande", async () => {
      const decide = async (reference, reason, button, label) => {
        await card(reference).getByRole('button', { name: 'Traiter la demande' }).click();
        assert.ok(await card(reference).getByRole('button', { name: button }).isDisabled(), 'motif obligatoire');
        await card(reference).locator('textarea').fill(reason);
        await card(reference).getByRole('button', { name: button }).click();
        await card(reference).getByText(label, { exact: false }).first().waitFor();
      };
      await decide(angular, 'Dossier complet', 'Accepter la demande', 'Acceptée');
      await decide(viaTelegram, 'Revenus insuffisants', 'Refuser la demande', 'Refusée');
      assert.equal((await call(advisor.token, 'PATCH', `/credits/${angular}/reject`, { reason: 'Trop tard' })).status, 409);
      return 'une seconde decision est refusee (409)';
    });
    await test(7, "Mise a jour du statut dans l'espace client", async () => {
      await alice.menu('Mes demandes');
      for (const [reference, status, reason] of [[angular, 'Acceptée', 'Dossier complet'], [viaTelegram, 'Refusée', 'Revenus insuffisants']]) {
        const item = alice.page.locator('article', { hasText: reference });
        await item.getByText(status).waitFor(); await item.getByText(reason).waitFor();
      }
      await alice.shot('06-mes-demandes');
    });
    await test(8, 'Actualisation des statistiques du dashboard', async () => {
      const after = await metrics();
      assert.deepEqual([after.pending, after.accepted, after.rejected], [pending.pending - 2, pending.accepted + 1, pending.rejected + 1]);
      assert.ok(after.averageProcessingSeconds > 0);
      await until('tuiles a jour', async () => (await advisor.page.locator('[data-metric=accepted]').textContent()).trim() === String(after.accepted));
      assert.equal((await advisor.page.locator('[data-metric=rejected]').textContent()).trim(), String(after.rejected));
      await advisor.shot('07-conseiller-apres');
      const tomorrow = new Date(Date.now() + 86400000).toISOString().slice(0, 10);
      await advisor.page.locator('input[type=date]').first().fill(tomorrow);
      await until('filtre par periode', async () => (await advisor.page.locator('[data-metric=accepted]').textContent()).trim() === '0');
      await advisor.page.getByText('Aucune demande ne correspond').waitFor();
      return `delai moyen ${after.averageProcessingSeconds} s, filtre par periode verifie`;
    });

    await test(9, "Un client ne voit pas les demandes d'un autre client", async () => {
      assert.equal((await call(bob.token, 'GET', '/credits/' + angular)).status, 404);
      assert.equal((await call(bob.token, 'GET', '/credits/' + angular, null, 'http://127.0.0.1:18085')).status, 404);
      const mine = (await call(bob.token, 'GET', '/credits/my-requests')).body.content;
      assert.ok(mine.every((credit) => credit.customerId === 2));
      assert.equal((await call(bob.token, 'GET', '/notifications')).body.content.length, 0);
      const statements = (await call(bob.token, 'GET', '/accounts/my-statements')).body;
      assert.deepEqual(statements.map((item) => item.accountId), ['DEMO-CURRENT-2']);
      return 'demandes, notifications et releves isoles, y compris sur le port du microservice';
    });
    await test(10, "Un client n'accede pas aux API conseiller", async () => {
      const service = 'http://127.0.0.1:18085';
      for (const base of [GATEWAY, service]) {
        for (const p of ['/credits', '/credits/dashboard']) {
          assert.equal((await call(alice.token, 'GET', p, null, base)).status, 403, base + p);
          assert.equal((await call(null, 'GET', p, null, base)).status, 401, base + p);
        }
        assert.equal((await call(alice.token, 'PATCH', `/credits/${angular}/accept`, { reason: 'x' }, base)).status, 403);
        assert.equal((await call(advisor.token, 'POST', '/credits', { amount: 10, durationMonths: 2 }, base)).status, 403);
      }
      for (const p of ['/customers', '/accounts', '/auth/users']) assert.equal((await call(alice.token, 'GET', p)).status, 403, p);
      assert.equal((await call(alice.token, 'POST', '/internal/telegram/token', { telegramUserId: TELEGRAM_USER })).status, 401);
      const forged = alice.token.split('.');
      const claims = JSON.parse(Buffer.from(forged[1], 'base64url')); claims.realm_access.roles = ['CONSEILLER'];
      forged[1] = Buffer.from(JSON.stringify(claims)).toString('base64url');
      assert.equal((await call(forged.join('.'), 'GET', '/credits/dashboard')).status, 401, 'jeton falsifie');
      for (const port of [8085, 8082]) assert.equal((await call(alice.token, 'GET', port === 8085 ? '/notifications' : '/accounts/my-statements', null, 'http://127.0.0.1:' + port)).status, 401);
      await alice.page.goto(APP + '/conseiller');
      await alice.page.getByRole('heading', { name: 'Mes demandes de crédit' }).waitFor();
      assert.equal(new URL(alice.page.url()).pathname, '/espace');
      return 'Gateway et acces directs : 401/403, jeton falsifie refuse, route Angular protegee';
    });

    const notices = async () => (await call(alice.token, 'GET', '/notifications?size=100')).body.content.filter((n) => [angular, viaTelegram].includes(n.reference));
    await test(12, 'Les notifications ne sont pas dupliquees', async () => {
      await until('notifications recues', async () => (await notices()).length === 2);
      const lines = kafka(['/opt/kafka/bin/kafka-console-consumer.sh', '--bootstrap-server', 'localhost:9092', '--topic', 'credit-events', '--from-beginning', '--timeout-ms', '6000'])
        .split('\n').filter((line) => line.includes(angular) || line.includes(viaTelegram));
      assert.equal(lines.length, 2, 'un evenement publie par decision');
      kafka(['/opt/kafka/bin/kafka-console-producer.sh', '--bootstrap-server', 'localhost:9092', '--topic', 'credit-events'], [...lines, ...lines].join('\n') + '\n');
      await until('rejeu consomme', () => lag() === 0);
      assert.equal((await notices()).length, 2);
      await alice.menu(/Notifications/);
      const refused = alice.page.locator('article', { hasText: viaTelegram });
      await refused.locator('.status', { hasText: 'Refusée' }).waitFor(); await refused.getByText('Motif du refus').waitFor(); await refused.getByText('Revenus insuffisants').waitFor();
      await alice.shot('08-notifications');
      await refused.getByRole('button', { name: 'Marquer comme lue' }).click();
      await refused.getByText(/^Lue/).waitFor();
      assert.equal((await notices()).filter((n) => n.read).length, 1);
      return '4 evenements rejoues dans Kafka, toujours 2 notifications ; lecture enregistree';
    });
    function lag() {
      const rows = kafka(['/opt/kafka/bin/kafka-consumer-groups.sh', '--bootstrap-server', 'localhost:9092', '--describe', '--group', 'notification-service'])
        .split('\n').map((line) => line.trim().split(/\s+/)).filter((columns) => columns[1] === 'credit-events');
      assert.ok(rows.length);
      return rows.reduce((sum, columns) => sum + (columns[5] === '-' ? 0 : Number(columns[5])), 0);
    }
    await test(13, 'Interactions avec Kafka', async () => {
      assert.equal(lag(), 0);
      return 'topic credit-events consomme sans retard. Kafka Streams et Spring Batch absents du depot : non testes';
    });

    await test('S1', 'Releve personnel', async () => {
      await alice.menu('Relevés');
      await alice.page.getByText('DEMO-CURRENT-1').waitFor(); await alice.page.getByText('DEMO-SAVING-1').waitFor();
      await alice.shot('09-releves');
    });
    await test('S2', 'Affichage telephone sans debordement', async () => {
      for (const user of [alice, advisor]) {
        await user.page.setViewportSize({ width: 375, height: 800 });
        await wait(200);
        assert.ok(await user.page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), user.name);
        await user.shot('10-mobile-' + user.name);
      }
    });
    await test('S3', 'Deconnexion', async () => {
      await alice.page.getByRole('button', { name: 'Se déconnecter' }).click();
      await alice.page.getByRole('button', { name: 'Se connecter' }).waitFor();
      await alice.page.goto(APP + '/espace');
      await alice.page.waitForURL(/localhost:8180/);
      return 'la route protegee redemande une connexion Keycloak';
    });
    assert.deepEqual([alice, bob, advisor].flatMap((user) => user.errors), [], 'erreurs JavaScript');
  } catch (error) {
    results.push({ status: 'ECHEC', details: error.message });
    console.error('ECHEC', error);
    process.exitCode = 1;
  } finally {
    fs.writeFileSync(path.join(output, 'results.json'), JSON.stringify(results, null, 2));
    await browser.close();
    telegram.close(); telegram.closeAllConnections();
  }
})();
