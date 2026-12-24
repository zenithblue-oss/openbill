# OpenBill Server setup

The server is optional: every app works without it. It keeps your devices in sync and holds
a copy of the books. Design: [10-server.md](10-server.md). Status: milestone S1d (server,
accounts, HTTP sync, pairing devices from the apps, pictures, scheduled server backups and
restore).

Pick one:

| Where | How | HTTPS |
| --- | --- | --- |
| This PC only | Run the JAR | Not needed (localhost) |
| Shop LAN (PC, Raspberry Pi) | Install script or Docker | Self-signed certificate, pinned by devices |
| VPS with a domain | Docker Compose with Caddy | Let's Encrypt, automatic |

Requirements: Linux, macOS or Windows with Java 17+ for the JAR; the runtime tarball and
Docker image bring their own Java. Memory: about 200-300 MB (Raspberry Pi 4/5 with 2 GB or a
1 GB VPS). Data lives in one directory; the server backs it up by itself (see Backups and
restore) and keeps those copies in that directory by default, so also copy them somewhere else.

## First admin

On first start, while no admin exists, the server prints a one-time setup command with a
setup token (`obst_...`), for example:

```sh
curl -X POST http://127.0.0.1:8090/api/v1/setup -H 'Content-Type: application/json' \
  -d '{"setupToken":"obst_...","username":"admin","password":"<at least 10 characters>"}'
```

Or create the admin from the shell (password typed twice, or from `OPENBILL_ADMIN_PASSWORD`):
`openbill-server admin create admin`. The token stops working once an admin exists, and a
new one is printed on each start until then.

Then sign in and create a workspace (one per business or group of firms):

```sh
curl -X POST http://127.0.0.1:8090/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"..."}'                      # accessToken, refreshToken
curl -X POST http://127.0.0.1:8090/api/v1/workspaces -H "Authorization: Bearer <accessToken>" \
  -H 'Content-Type: application/json' -d '{"name":"Sharma Traders"}'
```

## On this PC (localhost)

```sh
java -jar openbill-server-<version>.jar            # data in ./openbill-data, http://127.0.0.1:8090
OPENBILL_DATA_DIR=$HOME/openbill-server java -jar openbill-server-<version>.jar
```

`GET /healthz` answers `ok`; `GET /api/v1/version` shows the version and whether setup is
still needed.

## Shop LAN (PC or Raspberry Pi)

Read the script, then run it as root. It downloads the release over HTTPS, checks every file
against the release's `SHA256SUMS` and refuses on mismatch, creates the `openbill` user and
`/var/lib/openbill` (mode 0700), installs a hardened systemd service with its own Java
runtime (x64 and arm64), starts it, and prints the setup command and the certificate
fingerprint:

```sh
curl -fsSLO https://github.com/zenithblue-oss/openbill/releases/latest/download/install-server.sh
less install-server.sh
sudo bash install-server.sh            # or: --version v1.2.0, --docker
```

It listens on port 8090 on every interface with a self-signed certificate (created once, kept
in `/var/lib/openbill/keys`, so its fingerprint stays the same). Devices will pin that
fingerprint when they pair (the pairing link and QR code carry it); browsers and curl need `-k`. Settings:
`/etc/openbill/server.env`; logs: `journalctl -u openbill-server`.

If other devices cannot connect, the firewall may block the port. On a distribution with
firewalld: `sudo firewall-cmd --add-port=8090/tcp --permanent && sudo firewall-cmd --reload`;
with ufw: `sudo ufw allow 8090/tcp`. Allow it on your LAN only, not from the internet.

Without the script (any OS with Java 17+): run the JAR with `OPENBILL_SERVER_BIND=0.0.0.0` and
`OPENBILL_TLS_MODE=self_signed`.

## Connecting devices

Owner only, in the app: More > Sync server.

1. On the server, create a workspace and a one-time pairing code (valid 10 minutes, one use):
   `openbill-server workspace create "Sharma Traders" --user admin`, then
   `openbill-server pair create --workspace <id> --url https://192.168.1.20:8090`. It prints
   the code, the certificate SHA-256 of a self-signed server and an `openbill://pair?...` link.
2. First device: Sync server > Connect, paste the link, or type the server address and code
   (add the fingerprint for a self-signed server). If the server's workspace is empty, this
   device uploads its books and becomes the source; its invoice numbers carry on unchanged.
3. Another device: on a connected device open Sync server > Add another device (a QR code and
   a copyable link; the code works once), then on the new device scan it (Android), paste the
   link, or type the address and code. A device that joins a workspace with data downloads a
   snapshot, keeps its previous database as a safety copy, gets its own number series (for
   example `INV-A-0001`) and restarts once. On a new install the first-run screen has
   "Already use a sync server? Connect this device instead".
4. Changes sync in the background while the app is open, a few seconds after each save and
   about every minute otherwise; Sync now forces it. Edits made offline are sent when the
   server is reachable again. The screen shows the state, the devices and any change the
   server refused, with the reason.
5. Lost or stolen device: Sync server > Remove next to it, or
   `openbill-server device list` then `device revoke <id>`. It is cut off at once; changes it
   made offline stay on that device and are not applied (holding them for review is not built yet).
6. Disconnect this device keeps all data and numbering on it and works on its own again.
   Connecting it again needs a new code; if the server still lists the old entry, remove it
   first (the app tells you).

Plain `http` is accepted only to this PC. For a LAN server use https with the pinned
fingerprint; the app refuses http to other addresses unless you opt in, with a warning.
Item photos, logos and signatures sync; voucher attachments do not sync yet.

## VPS with a domain (Docker Compose and Caddy)

Point the domain's DNS at the VPS, open ports 80 and 443, then in a directory with
`docker-compose.yml` and `Caddyfile` (release files, or `server/deploy` in the repository)
create `.env`:

```sh
OPENBILL_DOMAIN=billing.example.com
OPENBILL_TLS_MODE=off
OPENBILL_SERVER_ALLOW_INSECURE_HTTP=true
OPENBILL_SERVER_TRUST_FORWARDED_FOR=true
OPENBILL_PUBLISH=127.0.0.1:8090
```

and run `docker compose --profile https up -d`. Caddy gets and renews the certificate; the
server speaks plain HTTP only on the private Compose network and its port is published on
localhost only. `docker compose logs openbill` shows the setup command (use
`https://billing.example.com` in it). Without `.env`, `docker compose up -d` runs the LAN
setup (self-signed HTTPS on 8090).

The image (`ghcr.io/zenithblue-oss/openbill-server`, linux/amd64 and linux/arm64) runs as an
unprivileged user with a read-only root file system; data is in the `openbill-data` volume.
If the image is not published for a release, build it from the repository after
`./gradlew :server:fatJar`: `docker build -f server/deploy/Dockerfile -t openbill-server .`
and set `OPENBILL_IMAGE=openbill-server` in `.env`.

## Raspberry Pi

Use Raspberry Pi OS (64-bit) or Ubuntu Server arm64 and the install script above (arm64
runtime), or Docker. A 32-bit OS is not supported by the runtime tarball; there, install Java
17+ and run the JAR. Prefer an SSD over an SD card for the data directory.

## Settings

`<data-dir>/server.toml` (or the file in `OPENBILL_CONFIG`), every key also settable as
`OPENBILL_<SECTION>_<KEY>` (environment wins). `OPENBILL_DATA_DIR` sets the data directory.
Unknown keys are an error, so typos do not pass silently.

```toml
[server]
bind = "127.0.0.1"            # 0.0.0.0 for every interface
port = 8090
allow_insecure_http = false   # plain HTTP off localhost is refused unless true (then warned on every start)
trust_forwarded_for = false   # only behind your own reverse proxy

[tls]
mode = "off"                  # off | self_signed | files
cert_file = "/etc/letsencrypt/live/example.com/fullchain.pem"   # files mode
key_file = "/etc/letsencrypt/live/example.com/privkey.pem"      # PKCS#8 PEM
hosts = "billing.lan, 192.168.1.10"   # extra names for the self-signed certificate

[limits]
login_attempts_per_minute = 5
max_push_ops = 500            # 500-5000; a lower value counts as 500
max_request_mb = 10
max_seed_mb = 512
max_blob_mb = 25              # one picture; 1-1024
max_workspace_blob_mb = 2048  # all pictures of a workspace
access_token_minutes = 15
refresh_token_days = 90

[backup]
interval_hours = 24           # 0 = no scheduled backups (warned at start); 1-8760
keep = 7                      # newest archives kept; 1-1000
dir = "/mnt/usb/openbill"     # default: <data-dir>/backups
passphrase_file = "/etc/openbill/backup.pass"   # optional; first line, 8+ characters; a path, never the secret itself
blob_grace_hours = 168        # unused pictures are deleted after this long, after a backup run
```

Data directory: `instance.sqlite` (accounts, hashed tokens, workspaces, audit),
`workspaces/<id>/projection.sqlite` and `oplog.sqlite`, `keys/` (self-signed certificate,
mode 0600), `backups/`. Commands: `openbill-server serve | version | admin create <name> |
workspace ... | pair create ... | device ... | token revoke <name> | audit verify | backup ...`.

## Backups and restore

The running server writes one archive per interval (first one a minute after start, then
whenever the newest is older than `interval_hours`). Each holds the accounts and audit log, the
config, and for every workspace its database, change log and pictures, copied consistently while
people keep working. Every archive is checked right after it is written (checksums, database
integrity, exact file list); only then are older ones pruned beyond `keep`. Set
`passphrase_file` to encrypt them; keep that passphrase safe, an encrypted archive cannot be
opened without it. TLS keys are not in the archive.

```sh
openbill-server backup now                 # one more archive, verified
openbill-server backup list
openbill-server backup verify              # the newest; or name an archive
openbill-server backup gc                  # sweep unused pictures now
```

**Restore (server stopped).** Restoring changes the server's history, so it asks first:

```sh
openbill-server backup restore openbill-server-20261128-184223.zip --workspace <id>            # only prints the plan
openbill-server backup restore openbill-server-20261128-184223.zip --workspace <id> --confirm  # does it
```

Leave out `--workspace` to restore the whole server (accounts and devices too). The current files
are moved to `restore-safety-<time>/` inside the data directory, never deleted; delete that
folder yourself when you are sure. After a restore, devices re-send any change the archive lacks
the next time they sync. If you pick an archive older than the last verified backup, the tool
refuses (changes would be lost) unless you add `--accept-lost-changes`; a device that already
discarded those changes then shows "The server was restored from an older backup" and keeps its
own data: disconnect it (keep changes) and connect it again with a new code. After a whole-server
restore, devices must be paired again (new tokens). Check the result with `audit verify` and by
starting the server.

**Use a server copy without the server.** Owner: Settings > Sync server > Download server backup in
the app, then Settings > Restore from backup on any device that is not connected (the app asks to
leave the server first). The business comes back unsynced with its pictures, and invoice numbers
continue where the server left off. From the admin side:
`openbill-server backup export --workspace <id> --out shop.openbill.zip [--from <archive>]`.
Staff PINs are per device and are not on the server; set them again after restoring.

Tip for phones on a hotspot: if the hotspot is IPv6-only the phone cannot reach the PC's IPv4
address; use the PC's IPv6 address in brackets, for example `https://[2409:...]:8090`.

## Security notes

- Passwords are hashed (PBKDF2-SHA256, 600,000 iterations); tokens are stored only as hashes
  and never logged; logs carry method, path, status and time only.
- Failed sign-ins and pairing attempts are throttled per address (doubling up to 64 minutes)
  and per account (a short lock, so a stranger cannot lock the owner out); the counters are
  stored, so a restart does not reset them.
- A pairing code is 12 characters, valid 10 minutes, one use, stored only as a hash. Treat the
  link or QR code like a password until it has been used.
- Device refresh tokens are bound to one device and replaced on every use; revoking a device
  ends its tokens at once. If an old token is presented again (a copied sign-in), the server
  revokes that device, writes `token.reuse` to the audit log, and the app shows "Signed out":
  pair it again with a new code (its unsent changes are kept and sent then).
- Pictures are stored by their SHA-256 under `workspaces/<id>/attachments/`, verified on upload
  and limited by `max_blob_mb` and `max_workspace_blob_mb`; pictures that nothing
  uses any more are deleted after a backup run (`blob_grace_hours`).
- Expired throttle rows, pairing codes and spent tokens are removed at start and then daily.
- Plain HTTP is refused except on localhost or with `allow_insecure_http`; there is no CORS.
- Keep the data directory private (the server creates it with mode 0700) and back it up.
