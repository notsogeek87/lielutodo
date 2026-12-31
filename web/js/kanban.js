import { fetchPaged } from './api.js';
import { icon } from './icons.js';
import { confirmDialog, esc, menu, promptDialog, toast } from './ui.js';

const byPosition = (a, b) => a.position - b.position || a.id - b.id;
const positionAt = (items, index) => {
  const previous = items[index - 1]?.position ?? 0;
  const next = items[index]?.position;
  return next == null ? previous + 65536 : (previous + next) / 2;
};

export async function loadBuckets(api, path) {
  const buckets = (await api('GET', path + '/tasks', { query: { page: 1, per_page: 100 } })).json();
  return Promise.all(buckets.sort(byPosition).map(async (bucket) => {
    const tasks = bucket.tasks ?? [];
    if (!(bucket.count > tasks.length)) return { ...bucket, tasks };
    return {
      ...bucket,
      tasks: await fetchPaged(api, path + '/tasks', {
        filter: `bucket_id = ${bucket.id}`, sort_by: 'position',
      }),
    };
  }));
}

export function mountKanban(root, { api, project, viewId, listHref, navigate, openTask, refreshTasks }) {
  const viewsPath = `/projects/${project.id}/views`;
  let views = [];
  let view;
  let buckets = [];
  let busy = false;
  let dragged = null;

  const manual = () => view?.bucket_configuration_mode === 'manual';
  const path = () => `${viewsPath}/${view.id}`;
  const bucketPath = (bucket) => `${path()}/buckets/${bucket.id}`;
  const request = async (method, endpoint, body) => (await api(method, endpoint, { body })).json();

  function draw(error = '') {
    const viewport = root.querySelector('.kanban-columns');
    const scroll = viewport?.scrollLeft ?? 0;
    const vertical = new Map([...root.querySelectorAll('.kanban-cards')].map((el) => [el.parentElement.dataset.bucket, el.scrollTop]));
    root.innerHTML = `
      <div class="view-head"><h1>${esc(project.title)}</h1><a class="btn" href="${esc(listHref)}">Liste</a></div>
      <div class="kanban-toolbar">
        ${views.length ? `<select class="field" aria-label="Tableau Kanban" data-board>${views.map((v) =>
          `<option value="${v.id}" ${v.id === view?.id ? 'selected' : ''}>${esc(v.title)}</option>`).join('')}</select>` : ''}
        <button class="btn primary" data-command="new-board">Nouveau tableau</button>
        ${view ? '<button class="icon-btn" data-command="board-menu" aria-label="Options du tableau">' + icon('more') + '</button>' : ''}
        <button class="icon-btn" data-command="refresh" aria-label="Actualiser le tableau">${icon('sync')}</button>
      </div>
      ${error ? `<p class="view-sub" role="alert">${esc(error)}</p>` : ''}
      ${view ? `<div class="kanban-columns">
        ${buckets.map((bucket) => `
          <section class="kanban-column" data-bucket="${bucket.id}">
            <header><h2>${esc(bucket.title)}</h2><span class="kanban-count">${bucket.tasks.length}${bucket.limit ? ` / ${bucket.limit}` : ''}</span>
              ${manual() ? `<button class="icon-btn" data-command="bucket-menu" aria-label="Options de la colonne ${esc(bucket.title)}">${icon('more')}</button>` : ''}
            </header>
            ${view.done_bucket_id === bucket.id || view.default_bucket_id === bucket.id ? `<div class="kanban-role">
              ${[view.default_bucket_id === bucket.id && 'Par défaut', view.done_bucket_id === bucket.id && 'Termine les tâches'].filter(Boolean).join(' · ')}
            </div>` : ''}
            <div class="kanban-cards">
              ${bucket.tasks.map((task) => `<article class="kanban-card" data-card="${task.id}" draggable="${manual()}">
                <button class="kanban-title" data-command="open-task">${task.done ? icon('check', 14) : ''}<span>${esc(task.title)}</span></button>
                ${manual() && (buckets.length > 1 || bucket.tasks.length > 1) ? `<button class="icon-btn" data-command="move-task" aria-label="Déplacer ${esc(task.title)}">${icon('more')}</button>` : ''}
              </article>`).join('')}
            </div>
            ${manual() ? '<button class="add-inline" data-command="new-task">+ Ajouter une tâche</button>' : ''}
          </section>`).join('')}
        ${manual() ? '<button class="btn kanban-add-column" data-command="new-bucket">+ Ajouter une colonne</button>' : ''}
      </div>` : error ? '' : '<p class="view-sub">Aucun tableau pour ce projet.</p>'}`;
    const columns = root.querySelector('.kanban-columns');
    if (columns) columns.scrollLeft = scroll;
    root.querySelectorAll('.kanban-cards').forEach((el) => { el.scrollTop = vertical.get(el.parentElement.dataset.bucket) ?? 0; });
  }

  async function load() {
    const nextViews = (await fetchPaged(api, viewsPath)).filter((v) => v.view_kind === 'kanban').sort(byPosition);
    const nextView = nextViews.find((v) => v.id === viewId) ?? nextViews[0];
    const nextBuckets = nextView ? await loadBuckets(api, `${viewsPath}/${nextView.id}`) : [];
    views = nextViews;
    view = nextView;
    buckets = nextBuckets.map((bucket) => ({
      ...bucket,
      tasks: bucket.tasks.filter((t) => !t.related_tasks?.parenttask?.length),
    }));
  }

  async function run(work, sync = false) {
    if (busy || !root.isConnected) return;
    busy = true;
    root.setAttribute('aria-busy', 'true');
    let error = '';
    try {
      await work();
    } catch (e) {
      error = e.message;
    }
    try {
      if (root.isConnected) await load();
    } catch (e) {
      error ||= e.message;
    } finally {
      if (root.isConnected) draw(error);
      busy = false;
      root.removeAttribute('aria-busy');
      if (sync) refreshTasks();
    }
  }

  const title = async (label, value) => (await promptDialog({ title: label, value, placeholder: 'Nom' }))?.value;
  const updateView = (patch) => request('POST', path(), { ...view, ...patch });
  const updateBucket = (bucket, patch) => request('POST', bucketPath(bucket), {
    title: bucket.title, limit: bucket.limit, position: bucket.position, ...patch,
  });
  const place = (id, bucket) => request('POST', bucketPath(bucket) + '/tasks', {
    task_id: id, project_view_id: view.id, bucket_id: bucket.id,
  });

  async function move(source, task, target, beforeId) {
    if (beforeId === task.id) return;
    const others = target.tasks.filter((item) => item.id !== task.id);
    const index = beforeId ? others.findIndex((item) => item.id === beforeId) : others.length;
    if (index < 0 || (source === target && source.tasks.indexOf(task) === index)) return;
    await run(async () => {
      if (source !== target) await place(task.id, target);
      await request('POST', `/tasks/${task.id}/position`, {
        project_view_id: view.id, position: positionAt(others, index),
      });
    }, source !== target);
  }

  async function boardMenu(button) {
    const action = await menu(button, [
      { label: 'Renommer le tableau', value: 'rename' },
      { label: 'Supprimer le tableau', value: 'delete', danger: true },
    ]);
    if (action === 'rename') {
      const name = await title('Renommer le tableau', view.title);
      if (name) await run(() => updateView({ title: name }));
    }
    if (action === 'delete' && await confirmDialog(`Supprimer le tableau « ${view.title} » ? Les tâches restent dans le projet.`)) {
      await run(() => request('DELETE', path()));
    }
  }

  async function bucketMenu(button, bucket) {
    const index = buckets.indexOf(bucket);
    const action = await menu(button, [
      { label: 'Renommer la colonne', value: 'rename' },
      ...(index > 0 ? [{ label: 'Déplacer à gauche', value: 'left' }] : []),
      ...(index < buckets.length - 1 ? [{ label: 'Déplacer à droite', value: 'right' }] : []),
      ...(view.default_bucket_id !== bucket.id ? [{ label: 'Définir par défaut', value: 'default' }] : []),
      ...(view.done_bucket_id !== bucket.id ? [{ label: 'Définir comme colonne de fin', value: 'done' }] : []),
      { label: 'Limite de tâches', value: 'limit' },
      ...(buckets.length > 1 ? [{ label: 'Supprimer la colonne', value: 'delete', danger: true }] : []),
    ]);
    if (action === 'rename') {
      const name = await title('Renommer la colonne', bucket.title);
      if (name) await run(() => updateBucket(bucket, { title: name }));
    }
    if (action === 'left' || action === 'right') {
      const others = buckets.filter((item) => item !== bucket);
      const position = positionAt(others, index + (action === 'left' ? -1 : 1));
      await run(() => updateBucket(bucket, { position }));
    }
    if (action === 'default') await run(() => updateView({ default_bucket_id: bucket.id }));
    if (action === 'done') await run(() => updateView({ done_bucket_id: bucket.id }));
    if (action === 'limit') {
      const value = (await promptDialog({ title: 'Limite de tâches (0 = illimitée)', value: String(bucket.limit || 0) }))?.value;
      if (value == null) return;
      const limit = Number(value);
      if (!/^\d+$/.test(value) || !Number.isSafeInteger(limit)) return toast('Saisissez un nombre entier positif ou zéro.');
      await run(() => updateBucket(bucket, { limit }));
    }
    if (action === 'delete' && await confirmDialog(`Supprimer la colonne « ${bucket.title} » ? Ses tâches seront déplacées vers la colonne par défaut.`)) {
      await run(() => request('DELETE', bucketPath(bucket)));
    }
  }

  root.addEventListener('change', (event) => {
    if (event.target.matches('[data-board]')) navigate(Number(event.target.value));
  });

  root.addEventListener('click', async (event) => {
    const button = event.target.closest('[data-command]');
    if (!button || busy) return;
    const bucket = buckets.find((item) => item.id === Number(button.closest('[data-bucket]')?.dataset.bucket));
    const task = bucket?.tasks.find((item) => item.id === Number(button.closest('[data-card]')?.dataset.card));

    switch (button.dataset.command) {
      case 'refresh': await run(async () => {}); break;
      case 'new-board': {
        const name = await title('Nouveau tableau');
        if (name) await run(async () => {
          const created = await request('PUT', viewsPath, { title: name, view_kind: 'kanban', bucket_configuration_mode: 'manual' });
          navigate(created.id);
        });
        break;
      }
      case 'board-menu': await boardMenu(button); break;
      case 'new-bucket': {
        const name = await title('Nouvelle colonne');
        if (name) await run(() => request('PUT', path() + '/buckets', { title: name, position: positionAt(buckets, buckets.length) }));
        break;
      }
      case 'bucket-menu': await bucketMenu(button, bucket); break;
      case 'open-task': openTask(task); break;
      case 'move-task': {
        const destination = await menu(button, [
          ...(bucket.tasks[0] !== task ? [{ label: 'Monter', value: 'up' }] : []),
          ...(bucket.tasks.at(-1) !== task ? [{ label: 'Descendre', value: 'down' }] : []),
          ...buckets.filter((item) => item !== bucket).map((item) => ({ label: item.title, value: item.id })),
        ]);
        if (destination === 'up' || destination === 'down') {
          const index = bucket.tasks.indexOf(task);
          await move(bucket, task, bucket, bucket.tasks[index + (destination === 'up' ? -1 : 2)]?.id);
        } else if (destination) {
          await move(bucket, task, buckets.find((item) => item.id === destination));
        }
        break;
      }
      case 'new-task': {
        const name = await title('Nouvelle tâche');
        if (name) await run(async () => {
          if (bucket.limit && bucket.tasks.length >= bucket.limit) throw new Error('Cette colonne a atteint sa limite de tâches.');
          const created = await request('PUT', `/projects/${project.id}/tasks`, { title: name });
          if (bucket.id !== (view.default_bucket_id || buckets[0].id) || bucket.id === view.done_bucket_id) {
            try {
              await place(created.id, bucket);
            } catch (e) {
              throw new Error(`La tâche a été créée. Son déplacement a échoué (${e.message}).`);
            }
          }
        }, true);
        break;
      }
    }
  });

  function clearDrop() {
    root.querySelector('.kanban-drop-target')?.classList.remove('kanban-drop-target');
  }

  root.addEventListener('dragstart', (event) => {
    const card = event.target.closest('[data-card]');
    if (!card || !manual() || busy) return event.preventDefault();
    dragged = { task: Number(card.dataset.card), bucket: Number(card.closest('[data-bucket]').dataset.bucket) };
    event.dataTransfer.effectAllowed = 'move';
    event.dataTransfer.setData('text/plain', card.dataset.card);
  });
  root.addEventListener('dragover', (event) => {
    const column = event.target.closest('[data-bucket]');
    if (!dragged || !column || busy) return;
    event.preventDefault();
    event.dataTransfer.dropEffect = 'move';
    clearDrop();
    (event.target.closest('[data-card]') ?? column).classList.add('kanban-drop-target');
  });
  root.addEventListener('dragleave', (event) => {
    if (!root.contains(event.relatedTarget)) clearDrop();
  });
  root.addEventListener('dragend', () => { dragged = null; clearDrop(); });
  root.addEventListener('drop', (event) => {
    const column = event.target.closest('[data-bucket]');
    if (!dragged || !column || busy) return;
    event.preventDefault();
    const source = buckets.find((item) => item.id === dragged.bucket);
    const target = buckets.find((item) => item.id === Number(column.dataset.bucket));
    const task = source.tasks.find((item) => item.id === dragged.task);
    const card = event.target.closest('[data-card]');
    const cardId = Number(card?.dataset.card);
    const index = target.tasks.findIndex((item) => item.id === cardId);
    let beforeId = cardId;
    if (card && cardId !== task.id) {
      const bounds = card.getBoundingClientRect();
      if (event.clientY >= bounds.top + bounds.height / 2) {
        beforeId = target.tasks[index + 1]?.id;
      }
    }
    dragged = null;
    clearDrop();
    move(source, task, target, beforeId);
  });

  root.innerHTML = '<p class="view-sub" role="status">Chargement du tableau…</p>';
  const refresh = () => { if (!dragged) return run(async () => {}); };
  refresh();
  return { refresh };
}
