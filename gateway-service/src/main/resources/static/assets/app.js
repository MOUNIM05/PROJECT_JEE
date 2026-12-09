const $ = (selector, root = document) => root.querySelector(selector);
const state = { customers: null, accounts: null, operations: [], errors: [], historyErrors: [], view: 'dashboard', search: '', accountType: '', customerId: '', operationAccount: '', operationPage: 0, operationRows: null, operationNext: false, refreshing: false, chatBusy: false };
const number = new Intl.NumberFormat('fr-MA', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const e = value => String(value ?? '').replace(/[&<>"']/g, char => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[char]));
const icon = name => `<svg class="icon" aria-hidden="true"><use href="#i-${name}"/></svg>`;
const money = (value, currency = true) => value == null ? '—' : number.format(Number(value)) + (currency ? ' MAD' : '');
const accounts = () => state.accounts ?? [];
const customers = () => state.customers ?? [];
const customer = id => customers().find(item => String(item.id) === String(id));
const account = id => accounts().find(item => item.id === id);
const owner = item => customer(item?.customerId)?.name ?? `Client #${item?.customerId ?? '—'}`;
const initials = name => String(name).trim().split(/\s+/).filter(Boolean).slice(0, 2).map(word => word[0]).join('').toUpperCase();
const accountType = type => type === 'SAVING' ? 'Épargne' : 'Compte courant';
const sum = items => items.reduce((total, item) => total + Number(item.balance), 0);
const matches = (...values) => !state.search || values.some(value => String(value ?? '').toLocaleLowerCase('fr').includes(state.search));
const date = value => value ? new Intl.DateTimeFormat('fr-FR', { day: '2-digit', month: 'short', year: 'numeric' }).format(new Date(value)) : '—';
const time = value => value ? new Intl.DateTimeFormat('fr-FR', { hour: '2-digit', minute: '2-digit' }).format(new Date(value)) : '';
const paths = { dashboard: 'Tableau de bord', clients: 'Clients', comptes: 'Comptes', operations: 'Opérations' };

async function api(path, options = {}) {
  let response;
  try {
    response = await fetch(path, { ...options, headers: { Accept: 'application/json', ...(options.body ? { 'Content-Type': 'application/json' } : {}), ...options.headers }, signal: AbortSignal.timeout(75000) });
  } catch (error) {
    throw new Error(error.name === 'TimeoutError' ? 'Le service met trop de temps à répondre. Réessayez dans un instant.' : 'Connexion impossible. Vérifiez que les services sont démarrés, puis réessayez.');
  }
  const text = await response.text();
  let data;
  try { data = text ? JSON.parse(text) : null; } catch { data = null; }
  if (!response.ok) {
    const fallback = response.status === 503 ? 'Service temporairement indisponible. Réessayez dans quelques instants.' : `La demande n’a pas abouti (HTTP ${response.status}).`;
    throw new Error(data?.detail || fallback);
  }
  return data;
}

async function load() {
  if (state.refreshing) return;
  state.refreshing = true;
  $('#view').setAttribute('aria-busy', 'true');
  $('[data-action="refresh"]').disabled = true;
  const results = await Promise.allSettled([api('/customers'), api('/accounts')]);
  state.errors = [];
  ['customers', 'accounts'].forEach((key, index) => {
    const result = results[index];
    state[key] = result.status === 'fulfilled' ? result.value : null;
    if (result.status === 'rejected') state.errors.push(`${index === 0 ? 'Clients' : 'Comptes'} : ${result.reason.message}`);
  });
  const histories = await Promise.allSettled(accounts().map(item => api(`/accounts/${encodeURIComponent(item.id)}/operations?size=20`)));
  state.operations = [];
  state.historyErrors = [];
  histories.forEach((result, index) => {
    if (result.status === 'fulfilled') state.operations.push(...result.value);
    else state.historyErrors.push(accounts()[index].id);
  });
  state.operations.sort((a, b) => new Date(b.operationDate) - new Date(a.operationDate) || b.id - a.id);
  state.refreshing = false;
  state.operationRows = null;
  state.operationPage = 0;
  $('#last-updated').textContent = `Mis à jour à ${time(new Date())}`;
  $('#connection-dot').className = `connection-dot ${state.errors.length ? 'offline' : 'online'}`;
  $('#connection-label').textContent = state.errors.length ? 'Connexion partielle' : 'Services connectés';
  $('#nav-customer-count').textContent = state.customers?.length ?? '—';
  $('[data-action="refresh"]').disabled = false;
  render();
  updateChatAccounts();
  if (state.operationAccount) await loadOperationPage();
}

function empty(title, description, action = '', actionLabel = '', image = 'wallet') {
  return `<div class="empty-state"><span class="empty-icon">${icon(image)}</span><h3>${e(title)}</h3><p>${e(description)}</p>${action ? `<button class="button secondary small" data-action="${action}">${icon('plus')}${e(actionLabel)}</button>` : ''}</div>`;
}

function metric(label, value, glyph, foot) {
  return `<article class="metric"><div class="metric-top">${label}<span class="metric-icon">${icon(glyph)}</span></div><div class="metric-value">${value}</div><p class="metric-foot">${foot}</p></article>`;
}

function render() {
  const title = paths[state.view];
  const descriptions = { dashboard: 'Bienvenue. Votre activité bancaire, en un regard.', clients: 'Des relations simples. Des informations toujours à portée de main.', comptes: 'Tous les comptes, leurs soldes et leurs propriétaires.', operations: 'Suivez chaque crédit et chaque débit, en toute clarté.' };
  const actions = { dashboard: ['new-operation', 'Nouvelle opération', 'plus'], clients: ['new-customer', 'Ajouter un client', 'plus'], comptes: ['new-account', 'Nouveau compte', 'plus'], operations: ['new-operation', 'Nouvelle opération', 'plus'] };
  const action = actions[state.view];
  $('#page-heading').innerHTML = `<div class="page-heading"><div><p class="eyebrow">${state.view === 'dashboard' ? 'UNE VUE CLAIRE, CHAQUE JOUR' : 'VOTRE ESPACE BANCAIRE'}</p><h1>${title}</h1><p class="page-subtitle">${descriptions[state.view]}</p></div><div class="heading-actions"><button class="button" data-action="${action[0]}">${icon(action[2])}${action[1]}</button></div></div>`;
  $('#breadcrumb-title').textContent = title;
  document.title = `${title} — Ebank`;
  document.querySelectorAll('[data-nav]').forEach(link => {
    const active = link.dataset.nav === state.view;
    link.classList.toggle('active', active);
    if (active) link.setAttribute('aria-current', 'page'); else link.removeAttribute('aria-current');
  });
  $('#global-error').innerHTML = state.errors.length ? `<div class="alert error">${icon('info')}<div>${state.errors.map(e).join('<br>')}<br><button class="text-button" data-action="refresh">Réessayer ${icon('refresh')}</button></div></div>` : '';
  $('#view').innerHTML = ({ dashboard: dashboardView, clients: clientsView, comptes: accountsView, operations: operationsView })[state.view]();
  $('#view').setAttribute('aria-busy', String(state.refreshing));
}

function dashboardView() {
  const all = accounts();
  const total = sum(all);
  const saving = sum(all.filter(item => item.type === 'SAVING'));
  const current = total - saving;
  const percent = total > 0 ? current / total * 100 : 0;
  const focus = all.find(item => matches(item.id, owner(item))) ?? all[0];
  const recent = state.operations.filter(operationMatches).slice(0, 5);
  const amount = value => `${money(value, false)}<span class="currency">MAD</span>`;
  return `<section class="metric-grid" aria-label="Chiffres clés">
    ${metric('Solde total', state.accounts ? amount(total) : '—', 'wallet', '<span class="tag">Portefeuille</span>Tous les comptes réunis')}
    ${metric('Clients', state.customers?.length ?? '—', 'users', 'Des profils à votre service')}
    ${metric('Comptes courants', state.accounts ? all.filter(item => item.type === 'CURRENT').length : '—', 'bank', 'Pour les opérations du quotidien')}
    ${metric('Épargne totale', state.accounts ? amount(saving) : '—', 'leaf', 'Le solde des comptes épargne')}
    </section><section class="dashboard-middle" aria-label="Votre portefeuille"><article class="panel"><div class="panel-header"><div><h2>Votre argent, en perspective</h2><p>Répartition des soldes par type de compte</p></div><span class="pill">MAD</span></div>
    ${state.accounts ? `<div class="distribution"><div class="donut" style="background:conic-gradient(var(--dark) 0 ${percent}%,#bbdb8b ${percent}% 100%)" role="img" aria-label="${e(money(current))} en comptes courants, ${e(money(saving))} en épargne"><div class="donut-center"><strong>${all.length}</strong><span>compte${all.length > 1 ? 's' : ''} au total</span></div></div><div class="distribution-legend"><div class="legend-item"><div class="legend-label"><span><i class="legend-dot"></i>Comptes courants</span><strong>${money(current)}</strong></div><div class="progress-track"><div class="progress-fill" style="width:${percent}%"></div></div></div><div class="legend-item"><div class="legend-label"><span><i class="legend-dot lime"></i>Épargne</span><strong>${money(saving)}</strong></div><div class="progress-track"><div class="progress-fill lime" style="width:${total > 0 ? 100 - percent : 0}%"></div></div></div></div></div>` : empty('Portefeuille indisponible', 'Actualisez la page quand le service bancaire sera disponible.')}</article>
    ${focus ? `<article class="balance-card"><div class="balance-top"><span>VOTRE COMPTE EN UN CLIN D’ŒIL</span>${icon('wallet')}</div><div class="balance-value">${money(focus.balance, false)}<span>MAD</span></div><p class="balance-id">${e(focus.id)}</p><div class="balance-bottom"><div class="balance-owner"><strong>${e(owner(focus))}</strong><small>${accountType(focus.type)}</small></div><button class="icon-button" data-action="account-details" data-id="${e(focus.id)}" aria-label="Consulter le compte ${e(focus.id)}">${icon('arrow')}</button></div></article>` : `<article class="balance-card"><div class="balance-top">VOTRE PROCHAIN CHAPITRE ${icon('wallet')}</div><h2 style="margin-top:25px">Un nouveau compte,<br>de nouvelles possibilités.</h2><div class="balance-bottom"><button class="button lime small" data-action="new-account">${icon('plus')}Ouvrir un compte</button></div></article>`}</section>
    <section class="panel"><div class="panel-header"><div><h2>Les derniers mouvements</h2><p>Un aperçu de vos opérations les plus récentes</p></div><a class="text-button" href="#/operations">Tout voir ${icon('arrow')}</a></div>${historyWarning()}${operationsTable(recent)}<div class="table-footer"><span>${recent.length} opération${recent.length > 1 ? 's' : ''} affichée${recent.length > 1 ? 's' : ''}</span><span>Montants fictifs · Devise MAD</span></div></section>`;
}

function clientsView() {
  const filtered = customers().filter(item => matches(item.name, item.email, item.id));
  return `<section class="panel"><div class="panel-header"><div><h2>Votre carnet de clients <span class="overview-count">${state.customers?.length ?? '—'}</span></h2><p>Chaque client, au bon endroit.</p></div></div>${state.customers === null ? empty('Clients indisponibles', 'Le service clients ne répond pas. Utilisez Actualiser pour réessayer.', '', '', 'users') : !filtered.length ? empty(state.search ? 'Aucun résultat' : 'Votre premier client vous attend', state.search ? 'Essayez un autre nom, email ou identifiant.' : 'Ajoutez un client pour ouvrir son premier compte.', 'new-customer', 'Ajouter un client', 'users') : `<div class="table-container"><table class="data-table"><caption class="sr-only">Liste des clients</caption><thead><tr><th>Client</th><th>Adresse email</th><th>Identifiant</th><th>Comptes</th><th class="right">Actions</th></tr></thead><tbody>${filtered.map(item => { const count = accounts().filter(a => a.customerId === item.id).length; return `<tr><td><div class="cell-person"><span class="avatar ${item.id % 2 === 0 ? 'blue' : ''}">${e(initials(item.name))}</span><span class="cell-primary">${e(item.name)}</span></div></td><td>${e(item.email)}</td><td><span class="pill">#${e(item.id)}</span></td><td><button class="text-button" data-action="customer-accounts" data-id="${item.id}">${state.accounts ? count : '—'} compte${count > 1 ? 's' : ''} ${icon('chevron')}</button></td><td><div class="cell-actions"><button class="icon-button" data-action="edit-customer" data-id="${item.id}" aria-label="Modifier ${e(item.name)}" title="Modifier">${icon('edit')}</button><button class="icon-button danger" data-action="delete-customer" data-id="${item.id}" aria-label="Supprimer ${e(item.name)}" title="Supprimer">${icon('trash')}</button></div></td></tr>`; }).join('')}</tbody></table></div><div class="table-footer"><span>${filtered.length} client${filtered.length > 1 ? 's' : ''}</span><span>Informations issues du service clients</span></div>`}</section>`;
}

function customerOptions(selected = '', emptyLabel = 'Tous les clients') {
  return `<option value="">${emptyLabel}</option>${customers().map(item => `<option value="${item.id}" ${String(selected) === String(item.id) ? 'selected' : ''}>${e(item.name)} · #${item.id}</option>`).join('')}`;
}

function accountsView() {
  const filtered = accounts().filter(item => (!state.accountType || item.type === state.accountType) && (!state.customerId || String(item.customerId) === state.customerId) && matches(item.id, owner(item), accountType(item.type)));
  return `<div class="panel-header" style="padding:0 0 18px"><h2>Vos comptes <span class="overview-count">${filtered.length}</span></h2><div class="list-toolbar"><label class="sr-only" for="account-type-filter">Type de compte</label><select id="account-type-filter"><option value="">Tous les types</option><option value="CURRENT" ${state.accountType === 'CURRENT' ? 'selected' : ''}>Compte courant</option><option value="SAVING" ${state.accountType === 'SAVING' ? 'selected' : ''}>Épargne</option></select><label class="sr-only" for="customer-filter">Client</label><select id="customer-filter">${customerOptions(state.customerId)}</select></div></div>
    ${state.accounts === null ? `<section class="panel">${empty('Comptes indisponibles', 'Le service bancaire ne répond pas. Actualisez dans quelques instants.')}</section>` : !filtered.length ? `<section class="panel">${empty(state.search || state.accountType || state.customerId ? 'Aucun compte ne correspond' : 'Tout commence par un compte', 'Ouvrez un compte courant ou épargne pour un client.', 'new-account', 'Ouvrir un compte')}</section>` : `<section class="account-grid" aria-label="Liste des comptes">${filtered.map(item => `<article class="account-tile ${item.type === 'SAVING' ? 'saving' : ''}"><div class="account-tile-top"><div><span class="type-tag ${item.type === 'SAVING' ? 'saving' : ''}">${accountType(item.type)}</span><button class="icon-button" data-action="account-details" data-id="${e(item.id)}" aria-label="Détails du compte ${e(item.id)}">${icon('up')}</button></div><p class="account-tile-balance">${money(item.balance, false)}<span>MAD</span></p><p class="account-id">${e(item.id)}</p></div><div class="account-tile-bottom"><div class="account-owner"><span class="avatar">${e(initials(owner(item)))}</span><div><strong>${e(owner(item))}</strong><small>Ouvert le ${date(item.createdAt)}</small></div></div><button class="button secondary small" data-action="new-operation" data-id="${e(item.id)}">${icon('swap')}Opérer</button></div></article>`).join('')}</section>`}`;
}

function operationMatches(item) {
  return matches(item.bankAccountId, owner(account(item.bankAccountId)), item.type === 'CREDIT' ? 'Crédit' : 'Débit', item.amount);
}

function historyWarning() {
  return state.historyErrors.length ? `<div class="alert">${icon('info')}L’historique de ${state.historyErrors.length} compte(s) est indisponible. Les autres opérations restent affichées.</div>` : '';
}

function operationsTable(items, compact = false) {
  if (!items.length) return empty('Aucun mouvement à afficher', state.search ? 'Aucune opération ne correspond à votre recherche.' : 'Vos crédits et débits apparaîtront ici.', '', '', 'swap');
  return `<div class="table-container"><table class="data-table"><caption class="sr-only">Historique des opérations</caption><thead><tr><th>Opération</th>${compact ? '' : '<th>Compte / Client</th>'}<th>Date</th><th class="right">Montant</th></tr></thead><tbody>${items.map(item => `<tr><td><div class="cell-person"><span class="op-icon ${item.type === 'DEBIT' ? 'debit' : ''}">${icon(item.type === 'CREDIT' ? 'down' : 'up')}</span><div><span class="cell-primary">${item.type === 'CREDIT' ? 'Crédit du compte' : 'Débit du compte'}</span><small class="cell-secondary">Opération #${item.id}</small></div></div></td>${compact ? '' : `<td><button class="text-button" data-action="account-details" data-id="${e(item.bankAccountId)}">${e(item.bankAccountId.length > 23 ? `${item.bankAccountId.slice(0, 8)}…${item.bankAccountId.slice(-4)}` : item.bankAccountId)}</button><small class="cell-secondary">${e(owner(account(item.bankAccountId)))}</small></td>`}<td>${date(item.operationDate)}<small class="cell-secondary">${time(item.operationDate)}</small></td><td class="right"><span class="amount ${item.type === 'CREDIT' ? 'credit' : 'debit'}">${item.type === 'CREDIT' ? '+' : '−'} ${money(item.amount)}</span></td></tr>`).join('')}</tbody></table></div>`;
}

function accountOptions(selected = '', emptyLabel = 'Tous les comptes') {
  return `<option value="">${emptyLabel}</option>${accounts().map(item => `<option value="${e(item.id)}" ${selected === item.id ? 'selected' : ''}>${e(owner(item))} · ${e(item.id)}</option>`).join('')}`;
}

function operationsView() {
  const rows = (state.operationAccount ? state.operationRows : state.operations) ?? [];
  const filtered = rows.filter(operationMatches);
  return `<section class="panel"><div class="panel-header"><div><h2>L’historique de vos mouvements</h2><p>${state.operationAccount ? 'Historique paginé du compte sélectionné' : 'Les 20 dernières opérations de chaque compte'}</p></div><div class="list-toolbar"><label class="sr-only" for="operation-filter">Filtrer par compte</label><select id="operation-filter">${accountOptions(state.operationAccount)}</select><button class="button secondary small" data-action="export" ${filtered.length ? '' : 'disabled'}>${icon('download')}Exporter</button></div></div>${historyWarning()}${state.operationAccount && state.operationRows === null ? '<div class="loading-inline"><span class="spinner"></span>Chargement de l’historique…</div>' : operationsTable(filtered)}<div class="table-footer"><span>${filtered.length} opération${filtered.length > 1 ? 's' : ''} affichée${filtered.length > 1 ? 's' : ''}</span>${state.operationAccount ? `<div class="pagination"><button class="icon-button" data-action="previous-operations" aria-label="Page précédente" ${state.operationPage > 0 ? '' : 'disabled'}>${icon('chevron')}</button><span>Page ${state.operationPage + 1}</span><button class="icon-button" data-action="next-operations" aria-label="Page suivante" ${state.operationNext ? '' : 'disabled'}>${icon('chevron')}</button></div>` : '<span>Sélectionnez un compte pour consulter tout son historique</span>'}</div></section>`;
}

let operationLoad = 0;
async function loadOperationPage() {
  const version = ++operationLoad;
  if (!state.operationAccount) { state.operationRows = null; render(); return; }
  state.operationRows = null;
  render();
  try {
    const rows = await api(`/accounts/${encodeURIComponent(state.operationAccount)}/operations?page=${state.operationPage}&size=10`);
    if (version !== operationLoad) return;
    state.operationRows = rows;
    state.operationNext = rows.length === 10;
  } catch (error) {
    if (version !== operationLoad) return;
    state.operationRows = [];
    state.operationNext = false;
    toast(error.message, true);
  }
  render();
}

function toast(message, error = false) {
  const element = document.createElement('div');
  element.className = `toast ${error ? 'error' : ''}`;
  element.innerHTML = `${icon(error ? 'info' : 'check')}<span>${e(message)}</span>`;
  $('#toasts').append(element);
  setTimeout(() => element.remove(), 6000);
}

function openModal(title, description, body, footer, glyph = 'wallet', wide = false) {
  const modal = $('#modal');
  modal.classList.toggle('detail-dialog', wide);
  delete modal.dataset.accountId;
  $('#modal-content').innerHTML = `<div class="modal-header"><div><span class="modal-icon">${icon(glyph)}</span><h2 id="modal-title">${e(title)}</h2>${description ? `<p>${e(description)}</p>` : ''}</div><button class="icon-button" data-action="close-modal" aria-label="Fermer">${icon('close')}</button></div>${body}${footer ?? ''}`;
  if (!modal.open) modal.showModal();
}

const formFooter = (label, danger = false) => `<div class="modal-footer"><button type="button" class="button secondary" data-action="close-modal">Annuler</button><button class="button ${danger ? 'danger' : ''}" type="submit" form="edit-form">${e(label)}</button></div>`;
const formBody = (kind, id, fields) => `<form id="edit-form" class="modal-body" data-kind="${kind}" data-id="${e(id)}"><div class="form-fields">${fields}</div><div class="modal-error" role="alert"></div></form>`;

function openCustomer(id = '') {
  const item = customer(id);
  openModal(item ? 'Modifier le client' : 'Un nouveau client', item ? 'Mettez ses coordonnées à jour.' : 'Commençons par faire connaissance.', formBody('customer', id, `<label class="field" for="customer-name">Nom complet<input id="customer-name" name="name" value="${e(item?.name)}" placeholder="Ex. : Samira Amrani" maxlength="100" autocomplete="name" required></label><label class="field" for="customer-email">Adresse email<input id="customer-email" type="email" name="email" value="${e(item?.email)}" placeholder="samira@example.test" maxlength="254" autocomplete="email" required><small>Utilisez une adresse fictive pour cette démonstration.</small></label>`), formFooter(item ? 'Enregistrer les modifications' : 'Ajouter le client'), 'users');
}

function openAccount(id = '') {
  const item = account(id);
  if (!item && !customers().length) { toast('Ajoutez d’abord un client pour lui ouvrir un compte.'); openCustomer(); return; }
  openModal(item ? 'Modifier le compte' : 'Un compte, de nouvelles possibilités', item ? 'Le type du compte peut être modifié. Le propriétaire reste identique.' : 'Choisissez son propriétaire et le type de compte.', formBody('account', id, `${item ? `<div class="selected-account-info"><span>${e(owner(item))}</span><strong>${money(item.balance)}</strong></div>` : `<label class="field" for="account-customer">Propriétaire du compte<select id="account-customer" name="customerId" required>${customerOptions(state.customerId, 'Sélectionnez un client')}</select></label>`}<label class="field" for="account-type">Type de compte<select id="account-type" name="type"><option value="CURRENT" ${item?.type === 'CURRENT' ? 'selected' : ''}>Compte courant</option><option value="SAVING" ${item?.type === 'SAVING' ? 'selected' : ''}>Épargne</option></select><small>${item ? 'Le solde et l’historique seront conservés.' : 'Le compte sera créé avec un solde de 0,00 MAD.'}</small></label>`), formFooter(item ? 'Enregistrer' : 'Ouvrir le compte'), 'wallet');
}

function openOperation(id = '') {
  if (!accounts().length) { toast('Ouvrez d’abord un compte pour effectuer une opération.'); openAccount(); return; }
  const selected = account(id)?.id ?? accounts()[0].id;
  openModal('Un nouveau mouvement', 'Créditez ou débitez un compte. Tous les montants sont simulés.', formBody('operation', '', `<div class="segment-control"><label><input type="radio" name="operationType" value="credit" checked><span>${icon('down')}Créditer</span></label><label><input type="radio" name="operationType" value="debit"><span>${icon('up')}Débiter</span></label></div><label class="field" for="operation-account">Compte concerné<select name="accountId" id="operation-account" required>${accountOptions(selected, 'Sélectionnez un compte')}</select></label><div id="operation-balance" class="selected-account-info"><span>Solde disponible</span><strong>${money(account(selected)?.balance)}</strong></div><label class="field" for="operation-amount">Montant en MAD<input id="operation-amount" name="amount" inputmode="decimal" placeholder="0,00" maxlength="21" required autocomplete="off"><small>Montant strictement positif, avec deux décimales maximum.</small></label>`), formFooter('Confirmer l’opération'), 'swap');
}

function confirmDelete(kind, id) {
  const item = kind === 'customer' ? customer(id) : account(id);
  if (!item) return;
  if (kind === 'account' && Number(item.balance) !== 0) { toast('Le solde doit être nul avant de supprimer ce compte.', true); return; }
  const count = kind === 'customer' ? accounts().filter(a => a.customerId === item.id).length : 0;
  const description = kind === 'customer' ? `Supprimer le profil de ${item.name} ?${count ? ` Ses ${count} compte(s) seront conservés, sans propriétaire disponible.` : ''}` : 'Ce compte à solde nul et son historique seront supprimés.';
  openModal(kind === 'customer' ? 'Supprimer ce client ?' : 'Supprimer ce compte ?', description, formBody(`delete-${kind}`, id, '<div class="alert error">Cette action est définitive pour les données de cette démonstration.</div>'), formFooter('Confirmer la suppression', true), 'trash');
}

let detailPage = 0;
async function showAccount(id, page = 0) {
  const item = account(id);
  if (!item) { toast('Ce compte n’est plus disponible.', true); return; }
  detailPage = page;
  openModal(accountType(item.type), 'Le détail du compte et ses mouvements, réunis.', `<div class="modal-body"><div class="detail-id">${e(item.id)}<button class="icon-button" data-action="copy" data-id="${e(item.id)}" aria-label="Copier l’identifiant du compte">${icon('copy')}</button></div><div class="detail-summary"><div><small>Solde disponible</small><strong>${money(item.balance)}</strong></div><div><small>Propriétaire</small><strong id="detail-owner">${e(owner(item))}</strong><p id="owner-status" class="small muted" style="margin-top:5px">Vérification du propriétaire…</p></div></div><div class="detail-actions"><button class="button small" data-action="new-operation" data-id="${e(id)}">${icon('swap')}Nouvelle opération</button><button class="button secondary small" data-action="edit-account" data-id="${e(id)}">${icon('edit')}Modifier</button><button class="button secondary small" data-action="ask-account" data-id="${e(id)}">${icon('spark')}Assistant</button><button class="button danger small" data-action="delete-account" data-id="${e(id)}" ${Number(item.balance) !== 0 ? 'disabled title="Le solde doit être nul pour supprimer le compte"' : ''}>${icon('trash')}Supprimer</button></div><div class="detail-section-title"><h3>Historique des opérations</h3><span class="muted small">Page ${page + 1}</span></div><div id="detail-history"><div class="loading-inline"><span class="spinner"></span>Chargement…</div></div></div>`, `<div class="modal-footer"><button class="button secondary" data-action="close-modal">Fermer</button></div>`, 'wallet', true);
  $('#modal').dataset.accountId = id;
  const [lookup, history] = await Promise.allSettled([api(`/accounts/${encodeURIComponent(id)}/owner`), api(`/accounts/${encodeURIComponent(id)}/operations?page=${page}&size=10`)]);
  if (!$('#modal').open || $('#modal').dataset.accountId !== id || detailPage !== page) return;
  if (lookup.status === 'fulfilled' && lookup.value.status === 'AVAILABLE') {
    $('#detail-owner').textContent = lookup.value.customer.name;
    $('#owner-status').textContent = 'Propriétaire confirmé';
  } else {
    $('#detail-owner').textContent = `Client #${item.customerId}`;
    $('#owner-status').textContent = lookup.status === 'fulfilled' && lookup.value.status === 'NOT_FOUND' ? 'Client introuvable' : 'Service clients indisponible';
  }
  $('#detail-history').innerHTML = history.status === 'fulfilled' ? `${operationsTable(history.value, true)}<div class="table-footer"><span>${history.value.length} opération(s)</span><div class="pagination"><button class="icon-button" data-action="detail-previous" data-id="${e(id)}" aria-label="Page précédente de l’historique" ${page > 0 ? '' : 'disabled'}>${icon('chevron')}</button><button class="icon-button" data-action="detail-next" data-id="${e(id)}" aria-label="Page suivante de l’historique" ${history.value.length === 10 ? '' : 'disabled'}>${icon('chevron')}</button></div></div>` : `<div class="alert error">${e(history.reason.message)}</div>`;
}

async function submitForm(event) {
  event.preventDefault();
  const form = event.target;
  const data = Object.fromEntries(new FormData(form));
  const kind = form.dataset.kind;
  const id = form.dataset.id;
  const error = $('.modal-error', form);
  const button = $('[type="submit"][form="edit-form"]');
  const original = button.textContent;
  button.disabled = true;
  button.innerHTML = '<span class="spinner"></span> En cours…';
  error.textContent = '';
  let message;
  try {
    if (kind === 'customer') {
      if (!data.name.trim()) throw new Error('Le nom du client est obligatoire.');
      await api(`/customers${id ? `/${encodeURIComponent(id)}` : ''}`, { method: id ? 'PUT' : 'POST', body: JSON.stringify({ name: data.name.trim(), email: data.email.trim() }) });
      message = id ? 'Les coordonnées du client ont été mises à jour.' : 'Le nouveau client a été ajouté.';
    } else if (kind === 'account') {
      const payload = { type: data.type };
      if (!id) payload.customerId = Number(data.customerId);
      await api(`/accounts${id ? `/${encodeURIComponent(id)}` : ''}`, { method: id ? 'PUT' : 'POST', body: JSON.stringify(payload) });
      message = id ? 'Le compte a été mis à jour.' : 'Le compte est ouvert. Son solde initial est de 0,00 MAD.';
    } else if (kind === 'operation') {
      const amount = data.amount.trim().replace(',', '.');
      if (!/^\d{1,17}(\.\d{1,2})?$/.test(amount) || Number(amount) <= 0) throw new Error('Saisissez un montant positif, avec deux décimales maximum.');
      await api(`/accounts/${encodeURIComponent(data.accountId)}/${data.operationType}`, { method: 'POST', body: JSON.stringify({ amount }) });
      message = `${data.operationType === 'credit' ? 'Crédit' : 'Débit'} de ${money(amount)} enregistré.`;
    } else if (kind.startsWith('delete-')) {
      const resource = kind === 'delete-customer' ? 'customers' : 'accounts';
      await api(`/${resource}/${encodeURIComponent(id)}`, { method: 'DELETE' });
      if (kind === 'delete-account' && state.operationAccount === id) state.operationAccount = '';
      if (kind === 'delete-customer' && state.customerId === id) state.customerId = '';
      message = kind === 'delete-customer' ? 'Le client a été supprimé.' : 'Le compte a été supprimé.';
    }
    $('#modal').close();
    toast(message);
    await load();
  } catch (reason) {
    if (form.isConnected) error.textContent = reason.message;
    else toast(reason.message, true);
  } finally {
    if (button.isConnected) { button.disabled = false; button.textContent = original; }
  }
}

function updateChatAccounts(id = '') {
  const select = $('#chat-account');
  const selected = id || select.value;
  select.innerHTML = accountOptions(selected, 'Aucun compte sélectionné');
}

function showChat(id = '') {
  updateChatAccounts(id || $('#chat-account').value || accounts()[0]?.id || '');
  const dialog = $('#chat-dialog');
  if (!dialog.open) dialog.showModal();
  $('#chat-input').focus();
}

function assistantContent(response) {
  const answer = response.answer ?? 'Aucune réponse reçue.';
  if (response.mode !== 'demo') return `<p>${e(answer)}</p>`;
  const start = answer.indexOf('\n');
  let data;
  try { data = JSON.parse(answer.slice(start + 1)); } catch { return `<p>${e(answer)}</p>`; }
  if (data && !Array.isArray(data) && Object.hasOwn(data, 'balance')) return `<p>Voici le solde du compte sélectionné.</p><div class="chat-balance">${money(data.balance)}</div><small class="muted">${e(data.accountId)}</small>`;
  const entries = Array.isArray(data) ? data : [data];
  if (!entries.length) return '<p>Aucun résultat pour cette consultation.</p>';
  return entries.map(item => {
    if (item.name) return `<div class="chat-result"><strong>${e(item.name)}</strong><small>${e(item.email)} · Client #${e(item.id)}</small></div>`;
    if (item.balance != null) return `<div class="chat-result"><strong>${money(item.balance)}</strong><small>${e(item.id)} · ${accountType(item.type)}</small></div>`;
    if (item.amount != null) return `<div class="chat-result"><strong>${item.type === 'CREDIT' ? '+' : '−'} ${money(item.amount)}</strong><small>${date(item.operationDate)} · ${item.type === 'CREDIT' ? 'Crédit' : 'Débit'}</small></div>`;
    return `<p>${e(JSON.stringify(item, null, 2))}</p>`;
  }).join('');
}

function appendChat(content, role, html = false) {
  const element = document.createElement('div');
  element.className = `chat-message ${role}`;
  element.innerHTML = `<div class="message-label">${role === 'user' ? 'VOUS' : 'ASSISTANT EBANK'}</div>`;
  if (html) element.insertAdjacentHTML('beforeend', content);
  else { const text = document.createElement('p'); text.textContent = content; element.append(text); }
  $('#chat-messages').append(element);
  $('#chat-messages').scrollTop = $('#chat-messages').scrollHeight;
  return element;
}

async function sendChat(message) {
  const question = message.trim();
  if (!question || state.chatBusy) return;
  if (question.length > 2000) { toast('La question ne doit pas dépasser 2 000 caractères.', true); return; }
  state.chatBusy = true;
  $('.send-button').disabled = true;
  appendChat(question, 'user');
  $('#chat-input').value = '';
  const pending = appendChat('<span class="spinner"></span> Je consulte les informations…', 'assistant', true);
  try {
    const payload = { message: question, language: $('#chat-language').value };
    if ($('#chat-account').value) payload.accountId = $('#chat-account').value;
    const response = await api('/chat', { method: 'POST', body: JSON.stringify(payload) });
    pending.remove();
    const tools = { getAllCustomers: 'Liste des clients', getCustomerById: 'Fiche client', getCustomerAccounts: 'Comptes du client', getAccountBalance: 'Consultation du solde', getAccountOperations: 'Historique des opérations' };
    appendChat(`${assistantContent(response)}<span class="tool-tag">${response.mode === 'demo' ? 'Mode démo' : 'Mode IA'}${response.tool ? ` · ${e(tools[response.tool] ?? 'Consultation')}` : ''}</span>`, 'assistant', true);
  } catch (error) {
    pending.remove();
    appendChat(error.message, 'assistant');
    $('#chat-input').value = question;
  } finally { state.chatBusy = false; $('.send-button').disabled = false; }
}

function exportOperations() {
  const rows = (state.operationAccount ? state.operationRows ?? [] : state.operations).filter(operationMatches);
  const cell = value => { let text = String(value ?? ''); if (/^[=+\-@\t\r]/.test(text)) text = `'${text}`; return `"${text.replaceAll('"', '""')}"`; };
  const content = [['Identifiant', 'Date', 'Compte', 'Client', 'Type', 'Montant', 'Devise'], ...rows.map(item => [item.id, item.operationDate, item.bankAccountId, owner(account(item.bankAccountId)), item.type, item.amount, 'MAD'])].map(row => row.map(cell).join(';')).join('\r\n');
  const url = URL.createObjectURL(new Blob(['\uFEFF' + content], { type: 'text/csv;charset=utf-8' }));
  const link = document.createElement('a');
  link.href = url; link.download = `ebank-operations-${new Date().toISOString().slice(0, 10)}.csv`;
  document.body.append(link); link.click(); link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
  toast('L’export des opérations affichées est prêt.');
}

function closeMenu() { document.body.classList.remove('menu-open'); $('.mobile-menu').setAttribute('aria-expanded', 'false'); }
function navigate() {
  const target = location.hash.replace(/^#\/?/, '');
  state.view = Object.hasOwn(paths, target) ? target : 'dashboard';
  state.search = ''; $('#search').value = '';
  closeMenu(); render();
}

document.addEventListener('click', async event => {
  const trigger = event.target.closest('[data-action]');
  if (!trigger || trigger.disabled) return;
  const { action, id } = trigger.dataset;
  try {
    switch (action) {
      case 'menu': document.body.classList.toggle('menu-open'); trigger.setAttribute('aria-expanded', String(document.body.classList.contains('menu-open'))); break;
      case 'close-menu': closeMenu(); break;
      case 'refresh': await load(); break;
      case 'new-customer': openCustomer(); break;
      case 'edit-customer': openCustomer(id); break;
      case 'delete-customer': confirmDelete('customer', id); break;
      case 'new-account': openAccount(); break;
      case 'edit-account': openAccount(id); break;
      case 'delete-account': confirmDelete('account', id); break;
      case 'new-operation': openOperation(id); break;
      case 'account-details': await showAccount(id); break;
      case 'detail-next': await showAccount(id, detailPage + 1); break;
      case 'detail-previous': await showAccount(id, detailPage - 1); break;
      case 'customer-accounts': state.customerId = id; if (state.view === 'comptes') render(); else location.hash = '/comptes'; break;
      case 'close-modal': $('#modal').close(); break;
      case 'chat': showChat(); closeMenu(); break;
      case 'ask-account': $('#modal').close(); showChat(id); break;
      case 'close-chat': $('#chat-dialog').close(); break;
      case 'suggest': await sendChat(trigger.dataset.message); break;
      case 'copy': await navigator.clipboard.writeText(id); toast('L’identifiant du compte a été copié.'); break;
      case 'next-operations': state.operationPage++; await loadOperationPage(); break;
      case 'previous-operations': state.operationPage--; await loadOperationPage(); break;
      case 'export': exportOperations(); break;
    }
  } catch (error) { toast(error.message, true); }
});

document.addEventListener('submit', event => {
  if (event.target.id === 'edit-form') submitForm(event);
  if (event.target.id === 'chat-form') { event.preventDefault(); sendChat($('#chat-input').value); }
});
document.addEventListener('change', async event => {
  switch (event.target.id) {
    case 'account-type-filter': state.accountType = event.target.value; render(); break;
    case 'customer-filter': state.customerId = event.target.value; render(); break;
    case 'operation-filter': state.operationAccount = event.target.value; state.operationPage = 0; await loadOperationPage(); break;
    case 'operation-account': $('#operation-balance strong').textContent = money(account(event.target.value)?.balance); break;
  }
});
$('#search').addEventListener('input', event => { state.search = event.target.value.trim().toLocaleLowerCase('fr'); render(); });
$('#chat-input').addEventListener('keydown', event => { if (event.key === 'Enter' && !event.shiftKey) { event.preventDefault(); sendChat(event.target.value); } });
document.addEventListener('keydown', event => {
  if (event.key === '/' && !/INPUT|TEXTAREA|SELECT/.test(document.activeElement.tagName) && !$('#modal').open && !$('#chat-dialog').open) { event.preventDefault(); $('#search').focus(); }
  if (event.key === 'Escape') closeMenu();
});
for (const dialog of [$('#modal'), $('#chat-dialog')]) {
  dialog.addEventListener('click', event => { if (event.target === dialog) { const rect = dialog.getBoundingClientRect(); if (event.clientX < rect.left || event.clientX > rect.right || event.clientY < rect.top || event.clientY > rect.bottom) dialog.close(); } });
}
window.addEventListener('hashchange', navigate);
$('#year').textContent = new Date().getFullYear();
navigate();
load().catch(error => { state.refreshing = false; toast(error.message, true); });
