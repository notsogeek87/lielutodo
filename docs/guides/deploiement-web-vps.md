# Déployer LieluTodo Web sur le VPS

Ce guide sert à installer la PWA de production sur le VPS Liélu. Nginx sert les fichiers statiques de `web/` et relaie les routes de l’application vers Vikunja et Joplin. GitHub Actions déclenche une mise à jour par SSH après un build réussi de `main`.

## Première installation

Sur un poste d’administration, crée une clé SSH dédiée. Garde la clé privée sur ce poste et transfère uniquement la clé publique sur le VPS.

```sh
ssh-keygen -t ed25519 -N '' -f ./lielutodo-deploy
```

Fais pointer `todo.lielu.eu` vers le VPS. Avant la bascule depuis Vercel, note les anciens enregistrements et laisse les écritures hors ligne se synchroniser. Vérifie les enregistrements IPv4 et IPv6 avant de demander le certificat. Sur le VPS, lance l’installateur avec la clé publique dédiée.

```sh
bash installer-lielutodo-web.sh ./lielutodo-deploy.pub
```

Depuis la session d’administration du VPS, récupère l’entrée `known_hosts` à partir de la clé d’hôte publique installée sur le serveur.

```sh
awk '{print "todo.lielu.eu", $1, $2}' /etc/ssh/ssh_host_ed25519_key.pub
```

Dans les secrets Actions du dépôt, ajoute `LIELUTODO_DEPLOY_KEY` avec la clé privée dédiée et `LIELUTODO_KNOWN_HOSTS` avec cette entrée. Le workflow doit être sur `main` pour recevoir les notifications de fin du workflow `Build`.

## Validation et exploitation

Ouvre `https://todo.lielu.eu/`, connecte-toi et vérifie la lecture et la synchronisation des tâches et des notes. Vérifie ensuite le journal du workflow **Deploy LieluTodo Web** après un build réussi de `main`. Le compte SSH `lielutodo-deploy` exécute la commande de publication sans sudo.

Le lien `/var/www/lielutodo-web` mène à la version active. Les deux emplacements de publication sous `/var/www/lielutodo-deploy/` conservent la version active et, après deux publications réussies, la précédente. Pour revenir à Vercel pendant la migration, rétablis les anciens enregistrements DNS et vérifie le site après propagation.
