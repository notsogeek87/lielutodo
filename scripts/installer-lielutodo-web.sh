#!/usr/bin/env bash
set -euo pipefail

domain=todo.lielu.eu
root=/var/www/lielutodo-web
deploy_dir=/var/www/lielutodo-deploy
available=/etc/nginx/sites-available/$domain
enabled=/etc/nginx/sites-enabled/$domain
deploy_user=lielutodo-deploy
deploy_home=/var/lib/lielutodo-ssh

if [[ $# != 1 ]]; then
    echo "Usage : bash installer-lielutodo-web.sh chemin/cle-deploiement.pub" >&2
    exit 1
fi
mapfile -t key_lines < "$1"
if [[ ${#key_lines[@]} != 1 || ${key_lines[0]} != ssh-ed25519\ * ]]; then
    echo "Fournis une clé publique SSH Ed25519 sur une seule ligne." >&2
    exit 1
fi
ssh-keygen -lf "$1" >/dev/null
read -r key_type key_data _ <<< "${key_lines[0]}"

getent ahosts "$domain" >/dev/null || {
    echo "Crée d’abord l’enregistrement DNS de $domain vers le VPS." >&2
    exit 1
}
sudo -v
if id "$deploy_user" >/dev/null 2>&1; then
    echo "Compte de déploiement déjà présent : $deploy_user" >&2
    exit 1
fi
for path in "$root" "$deploy_dir" "$deploy_home" "$available" "$enabled"; do
    if sudo test -e "$path" || sudo test -L "$path"; then
        echo "Chemin déjà présent : $path" >&2
        exit 1
    fi
done
nginx_config=$(sudo nginx -T 2>&1)
if grep -Fq "$domain" <<<"$nginx_config"; then
    echo "Configuration Nginx existante pour $domain." >&2
    exit 1
fi

work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
cat > "$work/update-lielutodo-web" <<'UPDATE'
#!/usr/bin/env bash
set -euo pipefail
umask 022

deploy_dir=/var/www/lielutodo-deploy
repo=https://github.com/notsogeek87/lielutodo.git
api=https://api.github.com/repos/notsogeek87/lielutodo/actions/workflows/build.yml/runs
cd "$deploy_dir"
exec 9>deploy.lock
flock 9

sha=$(curl -fsS --connect-timeout 10 --max-time 30 \
    "$api?branch=main&status=success&per_page=1" |
    python3 -c 'import json, sys; print(json.load(sys.stdin)["workflow_runs"][0]["head_sha"])')
[[ "$sha" =~ ^[a-f0-9]{40}$ ]]

active=$(readlink current || true)
if [[ -n "$active" && "$(cat current/.revision)" == "$sha" ]]; then
    exit 0
fi
target=release-a
if [[ "$active" == release-a ]]; then
    target=release-b
fi

work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
git init -q "$work/repo"
git -C "$work/repo" remote add origin "$repo"
git -C "$work/repo" sparse-checkout set --no-cone '/web/'
git -C "$work/repo" fetch --quiet --depth=1 --filter=blob:none origin "$sha"
git -C "$work/repo" checkout --quiet --detach FETCH_HEAD
test -s "$work/repo/web/index.html"
test -s "$work/repo/web/sw.js"
if [[ -n "$(find "$work/repo/web" -type l -print -quit)" ]]; then
    echo "Lien symbolique inattendu dans web/." >&2
    exit 1
fi

rm -rf -- "$target"
install -d -m 0755 "$target"
tar -C "$work/repo/web" --exclude='./dev' --exclude='./test' \
    --exclude='./README.md' --exclude='./vercel.json' -cf - . |
    tar -C "$target" --no-same-owner -xf -
printf '%s\n' "$sha" > "$target/.revision"
ln -sfn "$target" .current-next
mv -Tf .current-next current
printf 'Révision déployée : %s\n' "$sha"
UPDATE

cat > "$work/nginx.conf" <<'NGINX'
server {
    listen 80;
    listen [::]:80;
    server_name todo.lielu.eu;

    root /var/www/lielutodo-web;
    index index.html;
    client_max_body_size 50m;

    add_header X-Content-Type-Options "nosniff" always;
    add_header Referrer-Policy "same-origin" always;
    add_header X-Frame-Options "DENY" always;
    add_header Content-Security-Policy "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob: https:; connect-src 'self' https:; manifest-src 'self'; worker-src 'self'; base-uri 'none'; form-action 'self'; frame-ancestors 'none'; object-src 'none'" always;
    add_header Permissions-Policy "camera=(), microphone=(), geolocation=(), payment=()" always;
    add_header Cross-Origin-Opener-Policy "same-origin" always;

    proxy_http_version 1.1;

    location = /.revision {
        return 404;
    }

    location = /sw.js {
        expires -1;
        try_files $uri =404;
    }

    location = /api/v1/login {
        proxy_set_header Host task.lielu.eu;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $remote_addr;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_pass http://127.0.0.1:3456;
    }

    location = /api/v1/user/token/refresh {
        proxy_set_header Host task.lielu.eu;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $remote_addr;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_pass http://127.0.0.1:3456;
    }

    location /vk/ {
        proxy_set_header Host task.lielu.eu;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $remote_addr;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_pass http://127.0.0.1:3456/;
    }

    location /jp/ {
        proxy_set_header Host notes.lielu.eu;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $remote_addr;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_pass http://127.0.0.1:22300/;
    }

    location / {
        try_files $uri $uri.html $uri/ =404;
    }
}
NGINX

sudo useradd --system --user-group --no-create-home \
    --home-dir "$deploy_home" --shell /bin/bash "$deploy_user"
sudo install -d -o root -g root -m 0755 "$deploy_home" "$deploy_home/.ssh"
sudo install -d -o "$deploy_user" -g "$deploy_user" -m 0755 "$deploy_dir"
sudo install -m 0755 "$work/update-lielutodo-web" /usr/local/sbin/update-lielutodo-web
sudo -u "$deploy_user" -H /usr/local/sbin/update-lielutodo-web
sudo ln -s "$deploy_dir/current" "$root"
sudo install -m 0644 "$work/nginx.conf" "$available"
sudo ln -s "$available" "$enabled"
if ! sudo nginx -t; then
    sudo unlink "$enabled"
    exit 1
fi
sudo systemctl reload nginx
sudo certbot --nginx --redirect -d "$domain"
curl -fsS -o /dev/null "https://$domain/"
curl -fsSI "https://$domain/sw.js"
printf 'restrict,command="/usr/local/sbin/update-lielutodo-web" %s %s\n' \
    "$key_type" "$key_data" > "$work/authorized_keys"
sudo install -o root -g root -m 0644 "$work/authorized_keys" "$deploy_home/.ssh/authorized_keys"
