// Écrans Notes du site : liste (recherche, carnets, partage, invitations), éditeur Markdown (barre de mise en forme,
// listes prolongées, annuler/rétablir, aperçu) et connexion au serveur Joplin. Mêmes règles que l'APK.
import { icon } from '../icons.js';
import { $, confirmDialog, esc, modal, promptDialog, toast } from '../ui.js';
import { servers } from '../servers.js';
import * as md from './markdown.js';
import { noteCategories, noteCategoryKey } from './note-categories.js';

const fmt = new Intl.DateTimeFormat('fr-FR', { dateStyle: 'medium', timeStyle: 'short' });
const HISTORY_PAUSE_MS = 1000;
const SAVE_DELAY_MS = 400;

const FOLDER_KEY = 'lielutodo.notesFolder';
/** Dernière liste de notes affichée (carnet choisi), retrouvée en revenant aux notes, même après rechargement. */
export function lastNotesHash() {
  try { const id = localStorage.getItem(FOLDER_KEY); return id ? `#/notes/${id}` : '#/notes'; } catch { return '#/notes'; }
}

/**
 * Remplace le contenu d'un élément seulement s'il a changé. L'écran est redessiné à chaque émission des stores
 * (synchro, invitations…) : réécrire un bouton entre l'appui et le relâchement perd le clic (« Nouvelle note » qui
 * ne réagit pas pendant une synchro). Rend vrai si le contenu a été remplacé.
 */
function setHtml(el, html) {
  if (el.dataset.html === html) return false;
  el.innerHTML = html;
  el.dataset.html = html;
  return true;
}

export function createNotesView(store, go) {
  let query = '';
  let showCategories = false;
  let selectedCategory = null;
  let categoryFolder = null;
  let editor = null; // { id, initial, history, redo, lastEditAt, timer, last, preview }

  // ---------- Connexion ----------
  // Adresse du serveur masquée : celle de la page cachée #/serveurs (ou celle de la session à renouveler).
  const connectForm = (title, text, { email = '', server = servers().joplin, onlyPassword = false } = {}) => `
    <form class="notes-connect" data-notes-connect>
      <h2>${esc(title)}</h2><p class="view-sub">${esc(text)}</p>
      <input type="hidden" name="server" value="${esc(server)}">
      <div class="fl" ${onlyPassword ? 'hidden' : ''}><label for="jp-mail">E-mail du compte Joplin</label><input class="field" id="jp-mail" name="email" type="email" value="${esc(email)}" autocomplete="username" required></div>
      <div class="fl"><label for="jp-pwd">Mot de passe Joplin</label><input class="field" id="jp-pwd" name="password" type="password" autocomplete="current-password" required></div>
      <div class="err" role="alert"></div>
      <button class="btn primary">Connecter mes notes</button>
      <small class="view-sub">Le mot de passe ouvre une session puis n'est pas conservé.</small>
    </form>`;

  function bindConnect(root) {
    const form = $('[data-notes-connect]', root);
    if (!form) return;
    form.addEventListener('submit', async (e) => {
      e.preventDefault();
      const f = form.elements;
      const btn = $('button', form);
      btn.disabled = true;
      btn.textContent = 'Connexion…';
      try {
        await store.connect(f.server.value, f.email.value.trim(), f.password.value);
        toast('Notes Joplin connectées');
        store.sync();
        store.refreshInvitations();
      } catch (ex) {
        $('.err', form).textContent = ex.message || 'Connexion impossible';
        btn.disabled = false;
        btn.textContent = 'Connecter mes notes';
      }
    });
  }

  // ---------- Liste ----------
  function renderList(content, folderId) {
    // Carnet mémorisé mais supprimé : retour à « Toutes ».
    if (folderId && store.state.folders.length && !store.folder(folderId)) { go('#/notes'); return; }
    try { localStorage.setItem(FOLDER_KEY, folderId || ''); } catch { /* confort */ }
    if (categoryFolder !== (folderId || '')) {
      categoryFolder = folderId || '';
      selectedCategory = null;
    }
    const key = `notes:${folderId || ''}`;
    if (content.dataset.view !== key) {
      content.dataset.view = key;
      content.innerHTML = '<div id="notes-head"></div><div id="notes-list"></div>';
      bindListEvents(content);
    }
    const s = store.state;
    const folder = folderId ? store.folder(folderId) : null;
    const connected = store.connected;
    const invitations = store.meta.invitations;
    const head = $('#notes-head', content);
    if (!$('#notes-search', head)) {
      head.innerHTML = `
        <div class="view-head"><h1 id="notes-title"></h1><span id="notes-actions" class="notes-actions"></span></div>
        <div id="notes-sync" class="notes-sync" aria-live="polite"></div>
        <div class="search-box notes-search">${icon('search', 16)}<input class="field" id="notes-search" type="search" placeholder="Rechercher dans les notes" value="${esc(query)}" autocomplete="off"></div>
        <div class="notes-chips" id="notes-chips"></div>
        <div class="notes-chips" id="notes-categories" role="group" aria-label="Catégories de notes"></div>`;
      $('#notes-search', head).addEventListener('input', (e) => { query = e.target.value; drawList(content, folderId); });
    }
    $('#notes-title', head).textContent = folder ? folder.title : 'Notes';
    setHtml($('#notes-sync', head), syncStatus());
    document.title = `${folder ? folder.title : 'Notes'} – LieluTodo`;
    setHtml($('#notes-actions', head), `
      ${connected ? `<button class="btn${invitations.length ? ' primary' : ''}" data-nact="invitations" title="Carnets partagés et invitations">${icon('users', 16)} Partages${invitations.length ? ` · ${invitations.length}` : ''}</button>` : ''}
      ${folder && connected && !folder.parentId ? `<button class="btn" data-nact="share">${icon('userPlus', 16)} Partager</button>` : ''}
      ${folder ? `<button class="icon-btn" data-nact="delete-folder" title="Supprimer le carnet" aria-label="Supprimer le carnet">${icon('trash', 20)}</button>` : ''}
      <button class="icon-btn" data-nact="new-folder" title="Nouveau carnet" aria-label="Nouveau carnet">${icon('folderPlus', 20)}</button>
      <button class="btn primary" data-nact="new-note">${icon('plus', 16)} Nouvelle note</button>`);
    setHtml($('#notes-chips', head), s.folders.length ? `
      <a class="pill${folderId ? '' : ' sel'}" href="#/notes">Toutes</a>
      ${s.folders.map((f) => `<a class="pill${f.id === folderId ? ' sel' : ''}" href="#/notes/${f.id}">${f.shareId ? icon('users', 14) : icon('folder', 14)} ${esc(f.title)}${f.dirty ? ' ·' : ''}</a>`).join('')}` : '');
    drawList(content, folderId);
  }

  /** État de la synchro des notes, visible tant qu'elle tourne (la première peut prendre un moment). */
  function syncStatus() {
    if (!store.connected) return '';
    const m = store.meta;
    const s = store.state;
    const unsent = s.notes.filter((n) => n.dirty).length;
    if (m.syncing) {
      return `${icon('sync', 14, 'spin')} Synchronisation des notes…${m.progress ? ` ${m.progress} élément${m.progress > 1 ? 's' : ''} reçu${m.progress > 1 ? 's' : ''}` : ''}`;
    }
    if (m.needsLogin) return '';
    if (m.offline) return `${icon('offline', 14)} Serveur Joplin injoignable${unsent ? ` · ${unsent} note${unsent > 1 ? 's' : ''} à envoyer` : ''}`;
    if (unsent) return `${icon('sync', 14)} ${unsent} note${unsent > 1 ? 's' : ''} à envoyer`;
    if (s.lastSync) return `${icon('check', 14)} À jour · ${new Intl.DateTimeFormat('fr-FR', { hour: '2-digit', minute: '2-digit' }).format(s.lastSync)}`;
    return '';
  }

  function drawList(content, folderId) {
    const s = store.state;
    const q = query.trim().toLowerCase();
    const scoped = s.notes.filter((n) => !n.deleted && (!folderId || n.parentId === folderId));
    const categories = noteCategories(scoped.map((n) => n.title));
    if (selectedCategory !== null && !categories.some(({ key }) => key === selectedCategory)) selectedCategory = null;
    const category = showCategories ? selectedCategory : null;
    const categoryButton = (key, label) => {
      const active = category === key;
      return `<button class="pill${active ? ' sel' : ''}" data-nact="${key === null ? 'category-all' : 'category'}" data-category="${esc(key ?? '')}" aria-pressed="${active}">${esc(label)}</button>`;
    };
    setHtml($('#notes-categories', content), categories.length ? `
      <button class="pill${showCategories ? ' sel' : ''}" data-nact="categories" aria-pressed="${showCategories}">${icon('tag', 14)} Catégories</button>
      ${showCategories ? categoryButton(null, 'Toutes les catégories') + categories.map(({ key, label }) => categoryButton(key, label)).join('') : ''}
    ` : '');
    const notes = scoped
      .filter((n) => category === null || noteCategoryKey(n.title) === category)
      .filter((n) => !q || n.title.toLowerCase().includes(q) || n.body.toLowerCase().includes(q))
      .sort((a, b) => b.userUpdatedTime - a.userUpdatedTime);
    const list = $('#notes-list', content);
    let banner = '';
    if (!store.connected) {
      banner = connectForm('Vos notes Joplin', 'Connectez votre serveur Joplin pour retrouver et modifier vos notes ici, comme dans l’app.');
    } else if (store.meta.needsLogin) {
      banner = connectForm('Session Joplin expirée', `Retapez le mot de passe de ${store.connection?.email || 'votre compte'}.`,
        { email: store.connection?.email, server: store.connection?.baseUrl, onlyPassword: true });
    }
    const folder = folderId ? store.folder(folderId) : null;
    const status = folder ? `<div class="view-sub">${folder.shareId ? `${icon('users', 14)} Carnet partagé` : folder.dirty ? 'Carnet pas encore envoyé à Joplin' : 'Carnet personnel'}</div>` : '';
    const firstSync = store.connected && store.meta.syncing && !store.state.lastSync && !q;
    const empty = !notes.length && firstSync
      ? `<div class="empty"><div class="big">${icon('sync', 40, 'spin')}</div><h2>Récupération de vos notes…</h2><p>La première synchronisation avec Joplin peut prendre un moment.${store.meta.progress ? ` ${store.meta.progress} élément${store.meta.progress > 1 ? 's' : ''} reçu${store.meta.progress > 1 ? 's' : ''}.` : ''}</p></div>`
      : !notes.length
      ? `<div class="empty"><div class="big">${icon('note', 40)}</div><h2>${q ? 'Aucun résultat' : 'Aucune note'}</h2><p>${q ? `Rien ne correspond à « ${esc(query)} ».` : 'Créez votre première note avec « Nouvelle note ».'}</p></div>` : '';
    const html = banner + status + notes.map((n) => {
      const f = store.folder(n.parentId);
      return `<a class="note-card" href="#/note/${n.id}">
        <div class="note-title">${esc(n.title || 'Sans titre')}</div>
        ${n.body.trim() ? `<div class="note-preview">${esc(md.plainPreview(n.body))}</div>` : ''}
        <div class="note-meta"><span>${esc(fmt.format(n.userUpdatedTime))}</span>${!folderId && f ? `<span>${icon(f.shareId ? 'users' : 'folder', 12)} ${esc(f.title)}</span>` : ''}${n.dirty ? `<span class="note-pending">${icon('offline', 12)} pas encore envoyée</span>` : ''}</div>
      </a>`;
    }).join('') + empty;
    // Formulaire de connexion en cours de saisie gardé tel quel ; liaison seulement pour un contenu neuf.
    if (setHtml(list, html)) bindConnect(list);
  }

  function bindListEvents(content) {
    // #content est le même élément pour toutes les pages : un seul écouteur, sinon un clic créerait plusieurs notes.
    if (content.dataset.notesBound) return;
    content.dataset.notesBound = '1';
    content.addEventListener('click', async (e) => {
      const b = e.target.closest('[data-nact]');
      if (!b) return;
      if (!content.dataset.view?.startsWith('notes:')) return;
      const folderId = content.dataset.view.split(':')[1] || '';
      switch (b.dataset.nact) {
        case 'categories':
        case 'category-all':
        case 'category': {
          const { nact, category } = b.dataset;
          if (nact === 'categories') {
            showCategories = !showCategories;
            if (!showCategories) selectedCategory = null;
          } else {
            selectedCategory = nact === 'category-all' || selectedCategory === category ? null : category;
          }
          drawList(content, folderId);
          // La rangée est rafraîchie avec les états aria-pressed : rendre le focus au même bouton.
          const buttons = $('#notes-categories', content).querySelectorAll('button');
          [...buttons].find((button) => button.dataset.nact === nact && button.dataset.category === category)?.focus();
          break;
        }
        case 'new-note': { const n = store.create(folderId); go(`#/note/${n.id}`); break; }
        case 'new-folder': {
          const r = await promptDialog({ title: 'Nouveau carnet', placeholder: 'Nom du carnet', confirm: 'Créer' });
          if (r?.value?.trim()) { const f = store.createFolder(r.value); go(`#/notes/${f.id}`); store.sync(); }
          break;
        }
        case 'share': openShare(folderId); break;
        case 'delete-folder': {
          const f = store.folder(folderId);
          if (!f) break;
          const count = store.state.notes.filter((n) => !n.deleted && n.parentId === folderId).length;
          const msg = `Supprimer le carnet « ${f.title} »${count ? ` et ses ${count} note${count > 1 ? 's' : ''}` : ''} ? `
            + 'Ses sous-carnets aussi. Tout va dans la corbeille Joplin, d’où on peut encore le récupérer.'
            + (f.shareId ? ' Carnet partagé : il disparaît aussi pour les autres.' : '');
          if (!(await confirmDialog(msg))) break;
          store.removeFolder(folderId);
          toast(`« ${f.title} » supprimé`);
          go('#/notes');
          store.sync();
          break;
        }
        case 'invitations': openInvitations(); break;
        default: break;
      }
    });
  }

  // ---------- Partage ----------
  function openShare(folderId) {
    const f = store.folder(folderId);
    if (!f) return;
    const m = modal(`
      <div class="modal-head"><span class="grow">Partager « ${esc(f.title)} »</span><button class="icon-btn" data-close aria-label="Fermer">${icon('close')}</button></div>
      <div class="modal-body" style="display:grid;gap:10px">
        <p class="view-sub" style="margin:0">Invitez un compte du même serveur Joplin. Il accepte l'invitation dans Joplin ou LieluTodo, puis lit et modifie les notes de ce carnet.</p>
        <form class="share-form" data-invite><input class="field" name="email" type="email" placeholder="E-mail du compte Joplin" required><button class="btn primary">Inviter</button></form>
        <div class="err" role="alert" data-err></div>
        <div data-recipients><div class="view-sub">Chargement…</div></div>
      </div>
      <div class="modal-foot"><button class="btn danger" data-stop>Arrêter le partage</button><button class="btn" data-close>Fermer</button></div>`, { sheet: true });
    const err = (msg) => { $('[data-err]', m.root).textContent = msg || ''; };
    const load = async () => {
      try {
        const list = await store.shareRecipients(folderId);
        const label = { accepted: 'A accepté', rejected: 'A refusé', pending: 'Invitation en attente' };
        $('[data-recipients]', m.root).innerHTML = list.length
          ? list.map((r) => `<div class="share-row"><div class="grow"><div>${esc(r.email)}</div><div class="view-sub" style="margin:0">${label[r.status]}</div></div><button class="icon-btn" data-remove="${esc(r.shareUserId)}" aria-label="Retirer ${esc(r.email)}">${icon('userMinus', 18)}</button></div>`).join('')
          : '<div class="view-sub">Personne pour l’instant.</div>';
        $('[data-stop]', m.root).hidden = !store.folder(folderId)?.shareId;
      } catch (e) { err(e.message); }
    };
    load();
    $('[data-invite]', m.root).addEventListener('submit', async (e) => {
      e.preventDefault();
      const input = e.target.elements.email;
      const btn = $('button', e.target);
      btn.disabled = true;
      err('');
      try {
        await store.shareFolder(folderId, input.value.trim());
        toast(`Invitation envoyée à ${input.value.trim()}`);
        input.value = '';
        await load();
      } catch (ex) { err(ex.message); }
      btn.disabled = false;
    });
    m.root.addEventListener('click', async (e) => {
      if (e.target.closest('[data-close]')) { m.close(); return; }
      const rm = e.target.closest('[data-remove]');
      if (rm) {
        try { await store.removeShareRecipient(rm.dataset.remove); await load(); } catch (ex) { err(ex.message); }
      }
      if (e.target.closest('[data-stop]')) {
        if (!(await confirmDialog('Arrêter le partage ? Les participants n’auront plus accès à ce carnet. Vos notes restent intactes.', 'Arrêter'))) return;
        try { await store.stopSharing(folderId); toast(`« ${f.title} » n’est plus partagé`); m.close(); } catch (ex) { err(ex.message); }
      }
    });
  }

  /**
   * « Carnets partagés » : endroit permanent pour retrouver ses invitations (même sans notification, même refusées :
   * Joplin les garde et on peut encore les accepter), les carnets partagés avec soi et ceux qu'on partage.
   */
  function openInvitations() {
    const m = modal(`
      <div class="modal-head"><span class="grow">Carnets partagés</span><button class="icon-btn" data-close aria-label="Fermer">${icon('close')}</button></div>
      <div class="modal-body" data-list><div class="view-sub">Chargement…</div></div>`, { sheet: true, onClose: () => unsubscribe() });
    const owner = (inv) => inv.ownerName || inv.ownerEmail;
    const section = (title) => `<div class="menu-sub" style="padding:10px 0 2px">${esc(title)}</div>`;
    const hint = (text) => `<p class="view-sub" style="margin:2px 0 6px">${esc(text)}</p>`;
    const draw = () => {
      const all = store.meta.allInvitations;
      const idx = (inv) => all.indexOf(inv);
      const pending = all.filter((i) => i.status === 'pending');
      const accepted = all.filter((i) => i.status === 'accepted');
      const refused = all.filter((i) => i.status === 'rejected');
      const received = new Set(accepted.map((i) => i.folderId));
      const mine = store.state.folders.filter((f) => f.shareId && !received.has(f.id));
      $('[data-list]', m.root).innerHTML = section('Invitations en attente')
        + (pending.length ? pending.map((inv) => `
          <div class="share-row"><div class="grow"><div>${esc(owner(inv))} vous partage un carnet</div><div class="view-sub" style="margin:0">${esc(inv.ownerEmail)}</div></div>
          <button class="btn" data-refuse="${idx(inv)}">Refuser</button><button class="btn primary" data-accept="${idx(inv)}">Accepter</button></div>`).join('')
          : hint('Aucune. Une invitation reçue apparaît ici, même sans notification.'))
        + section('Partagés avec vous')
        + (accepted.length ? accepted.map((inv) => `<div class="share-row"><div class="grow"><div>${esc(store.folder(inv.folderId)?.title || 'Carnet partagé')}</div><div class="view-sub" style="margin:0">par ${esc(owner(inv))}</div></div></div>`).join('') : hint('Aucun carnet.'))
        + section('Vous partagez')
        + (mine.length ? mine.map((f) => `<div class="share-row"><div class="grow">${esc(f.title)}</div><button class="btn" data-manage="${esc(f.id)}">${icon('users', 16)} Membres</button></div>`).join('') : hint('Aucun carnet. Choisissez un carnet puis « Partager ».'))
        + (refused.length ? section('Refusées') + refused.map((inv) => `<div class="share-row"><div class="grow">Carnet de ${esc(owner(inv))}</div><button class="btn" data-accept="${idx(inv)}">Accepter</button></div>`).join('') : '');
    };
    const unsubscribe = store.subscribe(draw);
    store.refreshInvitations().then(draw);
    m.root.addEventListener('click', async (e) => {
      if (e.target.closest('[data-close]')) { m.close(); return; }
      const manage = e.target.closest('[data-manage]');
      if (manage) { m.close(); openShare(manage.dataset.manage); return; }
      const a = e.target.closest('[data-accept]');
      const r = e.target.closest('[data-refuse]');
      const inv = store.meta.allInvitations[Number((a || r)?.dataset.accept ?? (a || r)?.dataset.refuse)];
      if (!inv) return;
      try {
        await store.respondToInvitation(inv, !!a);
        toast(a ? 'Carnet partagé ajouté' : 'Invitation refusée');
        draw();
      } catch (ex) { toast(ex.message, { error: true }); }
    });
  }

  // ---------- Éditeur ----------
  function renderEditor(content, id) {
    const key = `note:${id}`;
    const n = store.note(id);
    if (!n || n.deleted) {
      if (editor?.id === id) editor = null;
      content.dataset.view = '';
      setTimeout(() => go('#/notes'), 0); // hors du rendu en cours
      return;
    }
    if (content.dataset.view === key && editor?.id === id) { drawEditorStatus(content); return; }
    content.dataset.view = key;
    editor = { id, initial: { title: n.title, body: n.body }, history: [], redo: [], lastEditAt: 0, timer: null, last: null, preview: false };
    // Note existante : ouverte en lecture (rendu mis en forme), le crayon passe en édition Markdown.
    // Une note encore vide (nouvelle) s'ouvre directement en édition.
    const startInPreview = Boolean(n.title.trim() || n.body.trim());
    document.title = `${n.title || 'Note'} – LieluTodo`;
    content.innerHTML = `
      <div class="note-editor">
        <div class="note-bar">
          <a class="icon-btn" href="${lastNotesHash()}" aria-label="Retour aux notes">${icon('chevronLeft', 20)}</a>
          <select class="field note-folder" aria-label="Carnet"></select>
          <span class="grow"></span>
          <button class="icon-btn" data-md="undo" title="Annuler (Ctrl+Z)" aria-label="Annuler">${icon('undo')}</button>
          <button class="icon-btn" data-md="redo" title="Rétablir (Ctrl+Maj+Z)" aria-label="Rétablir">${icon('redo')}</button>
          <button class="icon-btn" data-md="preview" title="Aperçu" aria-label="Aperçu">${icon('eye')}</button>
          <button class="icon-btn" data-md="delete" title="Supprimer la note" aria-label="Supprimer la note">${icon('trash')}</button>
        </div>
        <input class="note-title-input" maxlength="250" placeholder="Titre" value="${esc(n.title)}" aria-label="Titre">
        <div class="md-toolbar" role="toolbar" aria-label="Mise en forme">
          ${[['heading', 'Titre de section'], ['bold', 'Gras (Ctrl+B)'], ['italic', 'Italique (Ctrl+I)'], ['strike', 'Barré'], ['checkSquare', 'Case à cocher'], ['list', 'Liste à puces'], ['listOrdered', 'Liste numérotée'], ['quote', 'Citation'], ['code', 'Code'], ['link', 'Lien (Ctrl+K)']]
    .map(([k, label]) => `<button class="icon-btn" data-md="${k}" title="${label}" aria-label="${label}">${icon(k)}</button>`).join('')}
        </div>
        <textarea class="note-body" placeholder="Écrivez ici… (Markdown : la barre met en forme la ligne ou la sélection)" aria-label="Texte de la note"></textarea>
        <div class="note-preview-pane md" hidden></div>
        <div class="note-status view-sub"></div>
      </div>`;
    const title = $('.note-title-input', content);
    const body = $('.note-body', content);
    body.value = n.body;
    editor.last = { text: body.value, start: body.value.length, end: body.value.length };
    autosize(body);
    // Nouvelle note : on écrit tout de suite (focus immédiat, sinon les premières lettres tapées sont perdues).
    if (!n.title && !n.body) title.focus();
    if (startInPreview) togglePreview(content);

    title.addEventListener('input', () => scheduleSave(content));
    title.addEventListener('keydown', (e) => { if (e.key === 'Enter') { e.preventDefault(); body.focus(); } });
    body.addEventListener('input', () => {
      const next = { text: body.value, start: body.selectionStart, end: body.selectionEnd };
      const t = Date.now();
      if (t - editor.lastEditAt > HISTORY_PAUSE_MS || !editor.history.length) pushHistory(editor.last);
      editor.lastEditAt = t;
      const fixed = md.continueList(editor.last, next);
      if (fixed !== next) apply(body, fixed);
      editor.last = { text: body.value, start: body.selectionStart, end: body.selectionEnd };
      autosize(body);
      scheduleSave(content);
    });
    body.addEventListener('select', () => { editor.last = { text: body.value, start: body.selectionStart, end: body.selectionEnd }; });
    body.addEventListener('keyup', () => { editor.last = { text: body.value, start: body.selectionStart, end: body.selectionEnd }; });
    body.addEventListener('click', () => { editor.last = { text: body.value, start: body.selectionStart, end: body.selectionEnd }; });
    body.addEventListener('keydown', (e) => {
      const mod = e.ctrlKey || e.metaKey;
      if (!mod) return;
      const k = e.key.toLowerCase();
      const map = { b: 'bold', i: 'italic', k: 'link' };
      if (map[k]) { e.preventDefault(); e.stopPropagation(); tool(content, map[k]); }
      else if (k === 'z' && !e.shiftKey) { e.preventDefault(); undo(content); }
      else if ((k === 'z' && e.shiftKey) || k === 'y') { e.preventDefault(); redo(content); }
    });
    $('.note-folder', content).addEventListener('change', (e) => { store.setParent(id, e.target.value); });
    content.querySelector('.note-editor').addEventListener('mousedown', (e) => { if (e.target.closest('.md-toolbar [data-md]')) e.preventDefault(); });
    content.querySelector('.note-editor').addEventListener('click', async (e) => {
      const b = e.target.closest('[data-md]');
      if (!b) return;
      const k = b.dataset.md;
      if (k === 'undo') undo(content);
      else if (k === 'redo') redo(content);
      else if (k === 'preview') togglePreview(content);
      else if (k === 'delete') {
        if (!(await confirmDialog('Supprimer cette note ? Elle sera placée dans la corbeille de Joplin à la prochaine synchronisation.', 'Supprimer'))) return;
        clearTimeout(editor.timer);
        editor = null;
        store.remove(id);
        go(lastNotesHash());
        store.sync();
      } else tool(content, k);
    });
    drawEditorStatus(content);
  }

  const apply = (ta, v) => {
    ta.value = v.text;
    ta.setSelectionRange(v.start, v.end);
  };
  const autosize = (ta) => { ta.style.height = 'auto'; ta.style.height = `${Math.max(ta.scrollHeight, 240)}px`; };
  function pushHistory(v) {
    editor.history.push(v);
    if (editor.history.length > 100) editor.history.shift();
    editor.redo = [];
  }
  function tool(content, k) {
    const ta = $('.note-body', content);
    if (editor.preview) togglePreview(content);
    const cur = { text: ta.value, start: ta.selectionStart, end: ta.selectionEnd };
    const t = {
      bold: () => md.toggleWrap(cur, '**'), italic: () => md.toggleWrap(cur, '*'), strike: () => md.toggleWrap(cur, '~~'),
      code: () => md.toggleWrap(cur, '`'), heading: () => md.toggleLinePrefix(cur, md.HEADING),
      list: () => md.toggleLinePrefix(cur, md.BULLET), listOrdered: () => md.toggleLinePrefix(cur, md.NUMBERED),
      checkSquare: () => md.toggleCheckbox(cur), quote: () => md.toggleLinePrefix(cur, md.QUOTE), link: () => md.insertLink(cur),
    }[k];
    if (!t) return;
    const next = t();
    if (next.text === cur.text && next.start === cur.start) return;
    pushHistory(cur);
    editor.lastEditAt = 0;
    apply(ta, next);
    ta.focus();
    editor.last = next;
    autosize(ta);
    scheduleSave(content);
  }
  function undo(content) {
    const prev = editor.history.pop();
    if (!prev) return;
    const ta = $('.note-body', content);
    editor.redo.push({ text: ta.value, start: ta.selectionStart, end: ta.selectionEnd });
    apply(ta, prev);
    editor.last = prev;
    editor.lastEditAt = 0;
    autosize(ta);
    scheduleSave(content);
  }
  function redo(content) {
    const next = editor.redo.pop();
    if (!next) return;
    const ta = $('.note-body', content);
    editor.history.push({ text: ta.value, start: ta.selectionStart, end: ta.selectionEnd });
    apply(ta, next);
    editor.last = next;
    editor.lastEditAt = 0;
    autosize(ta);
    scheduleSave(content);
  }
  function togglePreview(content) {
    editor.preview = !editor.preview;
    const pane = $('.note-preview-pane', content);
    const ta = $('.note-body', content);
    pane.hidden = !editor.preview;
    ta.hidden = editor.preview;
    $('.md-toolbar', content).hidden = editor.preview;
    $('.note-title-input', content).readOnly = editor.preview;
    content.querySelectorAll('[data-md=undo], [data-md=redo]').forEach((b) => { b.hidden = editor.preview; });
    const btn = $('[data-md=preview]', content);
    if (btn) {
      btn.innerHTML = icon(editor.preview ? 'edit' : 'eye');
      btn.title = editor.preview ? 'Modifier' : 'Aperçu';
      btn.setAttribute('aria-label', btn.title);
    }
    if (editor.preview) {
      pane.innerHTML = md.renderMarkdown(ta.value) || '<p class="view-sub">Note vide.</p>';
      loadResources(pane);
    }
  }

  /** Images et pièces jointes Joplin de l'aperçu : téléchargées depuis le serveur (puis gardées hors ligne). */
  function loadResources(pane) {
    pane.querySelectorAll('img[data-jres]').forEach((img) => {
      img.classList.add('loading');
      store.resourceUrl(img.dataset.jres).then((url) => {
        img.classList.remove('loading');
        if (url) { img.src = url; return; }
        const miss = document.createElement('span');
        miss.className = 'md-img-missing';
        miss.textContent = `🖼 ${img.alt || 'Image'} — ${store.connected ? 'indisponible (serveur Joplin injoignable)' : 'connectez vos notes pour l’afficher'}`;
        img.replaceWith(miss);
      });
    });
    pane.querySelectorAll('a[data-jres-link]').forEach((a) => {
      a.addEventListener('click', async (e) => {
        e.preventDefault();
        const url = await store.resourceUrl(a.dataset.jresLink);
        if (url) window.open(url, '_blank', 'noopener');
        else toast('Pièce jointe indisponible : serveur Joplin injoignable.', { error: true });
      });
    });
  }

  function scheduleSave(content) {
    clearTimeout(editor.timer);
    editor.dirty = true;
    drawEditorStatus(content);
    editor.timer = setTimeout(() => flushSave(content), SAVE_DELAY_MS);
  }
  function flushSave(content) {
    if (!editor) return;
    clearTimeout(editor.timer);
    const title = $('.note-title-input', content)?.value ?? editor.initial.title;
    const body = $('.note-body', content)?.value ?? editor.initial.body;
    if (title !== editor.initial.title || body !== editor.initial.body) {
      store.save(editor.id, title.replace(/\n/g, ' '), body);
      editor.initial = { title, body };
    }
    editor.dirty = false;
    drawEditorStatus(content);
  }

  function drawEditorStatus(content) {
    if (!editor) return;
    const n = store.note(editor.id);
    const sel = $('.note-folder', content);
    if (sel) {
      const folders = store.state.folders;
      const html = (n?.parentId ? '' : '<option value="">Choisir un carnet</option>')
        + folders.map((f) => `<option value="${esc(f.id)}"${f.id === n?.parentId ? ' selected' : ''}>${esc(f.title)}${f.shareId ? ' (partagé)' : ''}</option>`).join('');
      if (sel.dataset.html !== html) { sel.innerHTML = html; sel.dataset.html = html; }
      sel.hidden = !folders.length;
    }
    $('[data-md=undo]', content)?.toggleAttribute('disabled', !editor.history.length);
    $('[data-md=redo]', content)?.toggleAttribute('disabled', !editor.redo.length);
    const words = ($('.note-body', content)?.value || '').split(/\s+/).filter(Boolean).length;
    const state = editor.dirty ? 'Enregistrement…'
      : n?.dirty && store.meta.syncing ? 'Envoi à Joplin…'
        : n?.dirty ? 'Enregistrée · pas encore envoyée à Joplin' : store.meta.syncing ? 'Enregistrée · synchronisation…' : 'Enregistrée · synchronisée';
    const el = $('.note-status', content);
    if (el) el.textContent = `${state} · ${words} mot${words > 1 ? 's' : ''}`;
  }

  /**
   * Sortie de l'éditeur (autre page) : enregistre la dernière frappe, donne un titre à une note qui n'en a pas,
   * supprime une note restée vide, puis synchronise.
   */
  function leave() {
    if (!editor) return;
    const content = document.getElementById('content');
    if (content?.dataset.view === `note:${editor.id}`) flushSave(content);
    const n = store.note(editor.id);
    editor = null;
    if (!n || n.deleted) return;
    if (!n.title.trim() && n.body.trim()) store.save(n.id, md.titleFromBody(n.body), n.body);
    else if (!n.title.trim() && !n.body.trim()) store.remove(n.id);
    store.sync();
  }

  /** Fermeture de l'onglet : au moins la dernière frappe est gardée en local. */
  function flushOnHide() {
    const content = document.getElementById('content');
    if (editor && content?.dataset.view === `note:${editor.id}`) flushSave(content);
  }

  return { renderList, renderEditor, leave, flushOnHide };
}

