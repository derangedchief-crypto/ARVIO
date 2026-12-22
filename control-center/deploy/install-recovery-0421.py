#!/usr/bin/env python3
"""Targeted recovery repair; preserve installed UI changes outside recovery."""
import argparse
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
from datetime import datetime, timezone
from html.parser import HTMLParser
from urllib.parse import urlsplit

START = 'async function recoveryHolds(epoch) {'
END = 'async function enrollments(epoch) {'


def merge_ui(installed, updated):
    section = updated[updated.index(START):updated.index(END, updated.index(START))]
    if START in installed:
        installed = installed[:installed.index(START)] + section + installed[installed.index(END, installed.index(START)):]
    else:
        if installed.count(END) != 1:
            raise ValueError('Unrecognized enrollment UI; no files changed.')
        installed = installed.replace(END, section + END, 1)
    if "['recovery-holds','Recovery holds','enrollments']" not in installed:
        marker = "['devices','Devices','devices'],"
        if installed.count(marker) != 1:
            raise ValueError('Unrecognized navigation; no files changed.')
        installed = installed.replace(marker, marker + "['recovery-holds','Recovery holds','enrollments'],", 1)
    if "else if (hash === 'recovery-holds')" not in installed:
        marker = "else if (hash === 'enrollments' && state.user.role === 'owner')"
        if installed.count(marker) != 1:
            raise ValueError('Unrecognized page router; no files changed.')
        installed = installed.replace(marker, "else if (hash === 'recovery-holds') await recoveryHolds(epoch);\n    " + marker, 1)
    if "'recovery-holds':'Recovery holds'" not in installed:
        marker = "enrollments:'Website settings',"
        if installed.count(marker) != 1:
            raise ValueError('Unrecognized page titles; no files changed.')
        installed = installed.replace(marker, marker + "'recovery-holds':'Recovery holds',", 1)
    return installed


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--site', default='/www/wwwroot/control.fecxbrfzku.net')
    parser.add_argument('--php', default='/www/server/php/84/bin/php')
    args = parser.parse_args()
    source = Path(__file__).resolve().parents[1]
    site = Path(args.site)
    version = (source / 'VERSION').read_text().strip()
    if version not in ('0.42.1', '0.42.2', '0.43.0', '0.43.1'):
        raise SystemExit('Unexpected update version.')
    if (site / 'VERSION').read_text().strip() not in ('0.42.0', '0.42.1', '0.42.2', '0.43.0', '0.43.1'):
        raise SystemExit('Unexpected installed version; review before updating.')
    paths = ['src/RecoveryHolds.php', 'public/assets/app.js', 'src/DeviceRecovery.php', 'src/Enrollment.php', 'VERSION']
    original = {name: (site / name).read_bytes() for name in paths}
    updates = {name: (source / name).read_bytes() for name in paths}
    backend_hash = hashlib.sha256(original[paths[0]]).hexdigest()
    if backend_hash not in ('f136483a004d37f6a2f2fcd4f69a668f4a79eadaf60319da35da5875e6b9ee6c', '65d817a44c460bf844c25d404d0a0125f82165b72a99d3d231dd952c61d1ee5e', '2744646f2804a3b52288e83efc8aa7fa02bdc4d9b2c3a10464dc700e5fef5f03') and original[paths[0]] != updates[paths[0]]:
        raise SystemExit('Recovery backend changed; refused to overwrite it.')
    recovery = 'src/DeviceRecovery.php'
    if hashlib.sha256(original[recovery]).hexdigest() != 'f028072d2b4c3d96c4ff041bcc5f721fc79c5695e94792b7245e62f6db3d3325' and original[recovery] != updates[recovery]:
        raise SystemExit('Device recovery service changed; refused to overwrite it.')
    enrollment = 'src/Enrollment.php'
    if hashlib.sha256(original[enrollment]).hexdigest() != '92ab68e905b02e4a29ab298536050768d42f0fec5f74e19ade7b601e1642b842' and original[enrollment] != updates[enrollment]:
        raise SystemExit('Enrollment service changed; refused to overwrite it.')
    updates[paths[1]] = merge_ui(original[paths[1]].decode(), updates[paths[1]].decode()).encode()
    # aaPanel releases may load an immutable portal bundle, not assets/app.js.
    # Repair the actual entry script and give it a new URL to avoid stale caches.
    html = (site / 'public/index.html').read_text()
    class Scripts(HTMLParser):
        def __init__(self):
            super().__init__()
            self.sources = []
        def handle_starttag(self, tag, attrs):
            if tag == 'script' and dict(attrs).get('src'):
                self.sources.append(dict(attrs)['src'])
    scripts = Scripts()
    scripts.feed(html)
    entries = []
    for url in scripts.sources:
        parsed = urlsplit(url)
        if parsed.scheme or parsed.netloc or not parsed.path.startswith('/assets/'):
            continue
        path = (site / 'public' / parsed.path.lstrip('/')).resolve()
        if not path.is_relative_to((site / 'public').resolve()):
            raise ValueError('Script path leaves the public directory.')
        text = path.read_text()
        if END in text:
            entries.append((url, parsed.path, text))
    if len(entries) != 1:
        raise ValueError('Cannot identify the single active application bundle.')
    url, old_path, entry = entries[0]
    asset = f'public/assets/control-recovery-{version}.js'
    new_url = url.replace(old_path, f'/assets/control-recovery-{version}.js', 1)
    original[asset] = (site / asset).read_bytes() if (site / asset).exists() else None
    original['public/index.html'] = html.encode()
    updates[asset] = merge_ui(entry, (source / 'public/assets/app.js').read_text()).encode()
    updates['public/index.html'] = html.replace(url, new_url).encode()
    paths = paths[:-1] + [asset, 'public/index.html', 'VERSION']
    subprocess.run([args.php, '-n', '-l', str(source / paths[0])], check=True)
    subprocess.run([args.php, '-n', '-l', str(source / recovery)], check=True)
    subprocess.run([args.php, '-n', '-l', str(source / enrollment)], check=True)
    backup = Path('/root/control-recovery-backups') / datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%S%fZ')
    backup.mkdir(parents=True, mode=0o700)
    for name in paths:
        saved = backup / name
        saved.parent.mkdir(parents=True, exist_ok=True)
        if original[name] is not None:
            shutil.copy2(site / name, saved)
    for name in paths:
        target = site / name
        current = target.read_bytes() if target.exists() else None
        if current != original[name]:
            raise RuntimeError('File changed during deployment: ' + name)
        stat = target.stat() if target.exists() else (site / 'public/assets/app.js').stat()
        fd, temporary = tempfile.mkstemp(dir=target.parent, prefix='.recovery-update-')
        try:
            with os.fdopen(fd, 'wb') as output:
                output.write(updates[name])
            os.chmod(temporary, stat.st_mode & 0o777)
            os.chown(temporary, stat.st_uid, stat.st_gid)
            os.replace(temporary, target)
        finally:
            if os.path.exists(temporary):
                os.unlink(temporary)
    print('Installed recovery page and owner restore action. Backup: ' + str(backup))


if __name__ == '__main__':
    main()
