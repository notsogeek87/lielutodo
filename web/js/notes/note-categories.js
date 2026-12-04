function categoryLabel(title) {
  const match = /^([^·]+)\s·\s(.+)$/su.exec(title.trim());
  return match && match[1].trim() && match[2].trim() ? match[1].trim() : null;
}

// Empty key means no prefix; a null filter displays every note.
export const noteCategoryKey = (title) => categoryLabel(title)?.toLowerCase() || '';

export function noteCategories(titles) {
  const prefixes = new Map();
  let unclassified = false;
  for (const title of titles) {
    const label = categoryLabel(title);
    if (!label) { unclassified = true; continue; }
    const key = label.toLowerCase();
    if (!prefixes.has(key)) prefixes.set(key, { key, label });
  }
  const categories = [...prefixes.values()].sort((a, b) => a.label.localeCompare(b.label, 'fr'));
  if (categories.length && unclassified) categories.push({ key: '', label: 'Sans préfixe' });
  return categories;
}

/** Apply the optional category and ordinary full-text search together. Input is already scoped to a notebook. */
export function filterNotesByCategory(notes, category, query) {
  const q = query.trim().toLowerCase();
  return notes.filter(({ title, body }) =>
    (category === null || noteCategoryKey(title) === category) &&
    (!q || title.toLowerCase().includes(q) || body.toLowerCase().includes(q)));
}
