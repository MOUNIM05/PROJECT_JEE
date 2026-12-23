export const session = { user: null, csrf: '', csrfHeader: 'X-CSRF-TOKEN', needsSetup: false, tokenRequired: false };
const e = value => String(value ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const icon = name => `<svg class="icon" aria-hidden="true"><use href="#i-${name}"/></svg>`;
export const roleName = role => ({ ADMIN: 'Administrateur', OPERATOR: 'Gestionnaire', VIEWER: 'Lecture seule' }[role] ?? role);
let onReady = async () => {};
let onEnd = () => {};
let locking;

export async function sessionFetch(path, options = {}) {
  const headers = new Headers(options.headers);
  if (options.method && !['GET', 'HEAD', 'OPTIONS'].includes(options.method.toUpperCase()) && session.csrf) headers.set(session.csrfHeader, session.csrf);
  return fetch(path, { ...options, headers, credentials: 'same-origin' });
}
export function lockSession(message = '') {
  if (locking) return locking;
  session.user = null;
  for (const dialog of document.querySelectorAll('dialog[open]')) dialog.close();
  document.body.classList.add('auth-locked');
  document.querySelector('#auth-screen').hidden = false;
  onEnd();
  document.querySelector('#auth-screen').innerHTML = '<div class="initial-loading"><span class="spinner"></span>Renouvellement de la session…</div>';
  locking = refreshSession().then(() => renderAccess(message)).catch(error => renderAccess(error.message)).finally(() => { locking = null; });
  return locking;
}
async function refreshSession() {
  let response = await sessionFetch('/auth/state', { signal: AbortSignal.timeout(15000) });
  if (response.status === 401) response = await sessionFetch('/auth/state');
  if (!response.ok) throw new Error('Le service de connexion est indisponible. Vérifiez le démarrage de la plateforme.');
  const data = await response.json();
  session.csrf = data.csrfToken; session.csrfHeader = data.csrfHeader;
  session.user = data.user; session.needsSetup = data.needsSetup; session.tokenRequired = data.setupTokenRequired;
  return data;
}
export async function initializeSession(ready, ended) {
  if (ready) onReady = ready;
  if (ended) onEnd = ended;
  try {
    await refreshSession();
    if (session.user) await unlock(); else renderAccess();
  } catch (error) {
    const root = document.querySelector('#auth-screen');
    root.hidden = false;
    root.innerHTML = `<div class="auth-form-side"><h2>Votre espace se prépare</h2><p>${e(error.message)}</p><button id="auth-retry" class="button">Réessayer</button></div>`;
  }
}
async function unlock() {
  document.body.classList.remove('auth-locked');
  document.querySelector('#auth-screen').hidden = true;
  const avatar = document.querySelector('#profile-button');
  avatar.textContent = session.user.name.split(/\s+/).slice(0,2).map(word => word[0]).join('').toUpperCase();
  avatar.title = `${session.user.name} · ${roleName(session.user.role)}`;
  document.querySelector('#environment-badge').innerHTML = `<span></span>${e(roleName(session.user.role))}`;
  document.querySelectorAll('[data-admin]').forEach(element => { element.hidden = session.user.role !== 'ADMIN'; });
  await onReady();
}
function renderAccess(message = '') {
  const setup = session.needsSetup;
  const root = document.querySelector('#auth-screen');
  root.hidden = false;
  root.innerHTML = `<div class="auth-story"><a class="brand" href="/" aria-label="Ebank"><span class="brand-mark"><i></i><i></i><i></i></span>ebank<span class="brand-dot">.</span></a><div class="auth-story-main"><p class="eyebrow">VOTRE ACTIVITÉ, EN CONFIANCE</p><h1>Une gestion claire.<br>Un espace <span>bien à vous.</span></h1><p>Clients, comptes, opérations et équipe : gardez le contrôle de votre activité, au même endroit.</p><div class="auth-features"><div class="auth-feature"><span>${icon('shield')}</span>Des accès adaptés à chaque rôle</div><div class="auth-feature"><span>${icon('wallet')}</span>Des données conservées après chaque session</div><div class="auth-feature"><span>${icon('swap')}</span>Des mouvements tracés et un historique conservé</div></div></div><p class="auth-story-footer">Ebank · Votre plateforme de gestion bancaire</p></div><div class="auth-form-side"><p class="eyebrow">${setup ? 'PREMIÈRE INSTALLATION' : 'VOTRE ESPACE SÉCURISÉ'}</p><h2>${setup ? 'Configurez votre espace.' : 'Heureux de vous retrouver.'}</h2><p>${setup ? 'Créez le premier compte administrateur. Vous pourrez ensuite inviter votre équipe et gérer ses accès.' : 'Connectez-vous avec le compte créé par votre administrateur.'}</p><form id="auth-form" data-setup="${setup}">${setup ? '<label class="field" for="auth-name">Votre nom complet<input id="auth-name" name="name" autocomplete="name" maxlength="100" required></label>' : ''}<label class="field" for="auth-email">Adresse email<input id="auth-email" name="email" type="email" autocomplete="username" maxlength="254" required></label><label class="field" for="auth-password">Mot de passe<input id="auth-password" name="password" type="password" autocomplete="${setup ? 'new-password' : 'current-password'}" ${setup ? 'minlength="12"' : ''} required>${setup ? '<small>Au moins 12 caractères. Choisissez un mot de passe personnel et unique.</small>' : ''}</label>${setup ? '<label class="field" for="auth-confirm">Confirmez le mot de passe<input id="auth-confirm" name="confirm" type="password" autocomplete="new-password" minlength="12" required></label>' : ''}${setup && session.tokenRequired ? '<label class="field" for="auth-setup-token">Code d’installation<input id="auth-setup-token" name="setupToken" type="password" autocomplete="off" required></label>' : ''}<div class="auth-error" role="alert">${e(message)}</div><button class="button" type="submit">${setup ? 'Créer mon espace' : 'Se connecter'} ${icon('arrow')}</button></form><p class="auth-notice">${setup ? 'Aucun compte ni mot de passe prédéfini. Votre administrateur et vos données seront conservés sur le stockage configuré.' : 'Votre session est personnelle. Déconnectez-vous lorsque vous quittez cet espace.'}</p></div>`;
}
export async function signOut() {
  const response = await sessionFetch('/auth/logout', { method: 'POST' });
  if (!response.ok && response.status !== 401) throw new Error('La déconnexion n’a pas abouti. Réessayez.');
  session.user = null;
  await refreshSession();
  lockSession('Vous êtes déconnecté.');
}
document.addEventListener('click', event => { if (event.target.closest('#auth-retry')) initializeSession(); });
document.addEventListener('submit', async event => {
  if (event.target.id !== 'auth-form') return;
  event.preventDefault();
  const form = event.target;
  if (form.dataset.busy === 'true') return;
  const data = Object.fromEntries(new FormData(form));
  const setup = form.dataset.setup === 'true';
  const error = form.querySelector('.auth-error');
  const button = form.querySelector('button');
  const label = button.innerHTML;
  error.textContent = '';
  form.dataset.busy = 'true'; button.disabled = true; button.innerHTML = '<span class="spinner"></span> Connexion…';
  try {
    await refreshSession();
    if (setup && !session.needsSetup) { renderAccess('L’espace existe déjà. Connectez-vous avec votre compte.'); return; }
    if (setup) {
      if (data.password !== data.confirm) throw new Error('Les deux mots de passe doivent être identiques.');
      const response = await sessionFetch('/auth/setup', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ name: data.name.trim(), email: data.email.trim(), password: data.password, setupToken: data.setupToken }) });
      if (!response.ok) { const body = await response.json(); throw new Error(body.detail || 'La configuration n’a pas abouti.'); }
    }
    const response = await sessionFetch('/auth/login', { method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded' }, body: new URLSearchParams({ username: data.email.trim(), password: data.password }).toString() });
    if (!response.ok) { const body = await response.json(); throw new Error(body.detail || 'Connexion refusée.'); }
    await refreshSession();
    await unlock();
  } catch (reason) { if (error.isConnected) error.textContent = reason.message; }
  finally { if (button.isConnected) { button.disabled = false; button.innerHTML = label; form.dataset.busy = 'false'; } }
});
