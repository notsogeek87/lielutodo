import test from 'node:test';
import assert from 'node:assert/strict';
import { noteCategories, noteCategoryKey } from '../js/notes/note-categories.js';

test('le premier point médian espacé définit le préfixe', () => {
  assert.equal(noteCategoryKey('  Contact · Anne · IMT Mines Alès'), 'contact');
  assert.equal(noteCategoryKey('Événement · Retour'), 'événement');
  for (const title of ['Note libre', 'A·B', 'Contact · ', ' · Titre', '']) {
    assert.equal(noteCategoryKey(title), '');
  }
});

test('les catégories sont triées et unifiées indépendamment de la casse', () => {
  assert.deepEqual(noteCategories(['Produit · Tests', 'Contact · Anne', 'contact · Patrice', 'Idée libre']), [
    { key: 'contact', label: 'Contact' },
    { key: 'produit', label: 'Produit' },
    { key: '', label: 'Sans préfixe' },
  ]);
  assert.deepEqual(noteCategories(['Une note', 'Une autre']), []);
});
