"""Prepare/export an offline course release, excluding runtime configuration."""
from __future__ import annotations
import argparse
from datetime import datetime
import gzip
import hashlib
import json
from pathlib import Path
import re
import shutil
import subprocess
import uuid
import zipfile

ROOT = Path(__file__).resolve().parents[1]
VERSION = '0.1.0-iteration5-agent.1'
# migrate_challenge_c.py imports the two B-era tools, so all three travel together.
# Agent+ adds its own upgrade tool, the read-only public probe and the demo data script.
SCRIPTS = ['migrate_iteration2.py', 'migrate_challenge_b.py', 'migrate_challenge_c.py',
           'verify_docker_challenge_c.py', 'verify_challenge_c_deploy.py', 'seed_challenge_c_demo.py',
           'migrate_agent.py', 'check_agent_public.py', 'seed_agent_demo.py']
FIXTURES = ['v8-schema.sql']  # challenge-B layout, used to build an "existing B volume" for the upgrade check
PUBLIC_DEPLOY_FILES = ['compose.yml', 'compose.https.yml', 'nginx.https.conf', '.env.example',
                       'init-env.ps1', 'init-env.sh', 'init-tls.ps1', 'init-tls.sh', 'README.md']
OPS_DOCS = [('iterationB', 'B-042-数据库字典与升级运维说明.md'), ('iterationC', 'C-040-数据库字典与升级运维说明.md'),
            ('iterationC', 'C-039-配置HTTPS图片卷与模拟器运行交接.md'), ('iterationC', 'C-046-测试环境与演示数据说明.md'),
            ('iterationC', 'C-041-候选版本与部署验证.md')]
AGENT_DOCS = {'runbook.md': 'agent-runbook.md', 'migrations.md': 'agent-migrations.md', 'demo-data.md': 'agent-demo-data.md'}
FORBIDDEN_SUFFIXES = ('.key', '.pem', '.p12', '.pfx')
IMAGES = ['oxstore/backend:' + VERSION, 'oxstore/frontend:' + VERSION, 'mysql:8.0.46']


def command(*args):
    result = subprocess.run(args, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=True)
    return result.stdout.decode('utf-8', errors='replace')


def copy_public_files(folder: Path):
    """Copy every file a deployment ships from the source tree; a missing source file is an error, never skipped."""
    for name in PUBLIC_DEPLOY_FILES:
        shutil.copy2(ROOT / 'deploy/docker' / name, folder / name)
        if name.endswith('.sh'):  # a Windows checkout may have CRLF; a CR breaks `sh` on Linux
            target = folder / name
            target.write_bytes(target.read_bytes().replace(b'\r\n', b'\n'))
    shutil.copy2(ROOT / 'docs/build.md', folder / 'build-guide.md')
    (folder / 'database').mkdir(exist_ok=True)
    (folder / 'scripts/fixtures').mkdir(parents=True, exist_ok=True)
    for name in SCRIPTS:
        shutil.copy2(ROOT / 'scripts' / name, folder / 'scripts' / name)
    for name in FIXTURES:
        shutil.copy2(ROOT / 'docs/test/fixtures' / name, folder / 'scripts/fixtures' / name)
    for directory, name in OPS_DOCS:
        shutil.copy2(ROOT / 'docs' / directory / name, folder / 'database' / name)
    # seed_agent_demo.py reads its catalogue and sample picture from the same relative path as in the repository
    fixtures = 'docs/iteration-agent/AG-048-本轮验收用例/fixtures'
    (folder / fixtures).mkdir(parents=True, exist_ok=True)
    for name in ('catalog.json', 'seed.png'):
        shutil.copy2(ROOT / fixtures / name, folder / fixtures / name)
    for source, target in AGENT_DOCS.items():
        shutil.copy2(ROOT / 'docs/iteration-agent' / source, folder / 'database' / target)


def prepare(folder: Path):
    folder.mkdir(parents=True, exist_ok=False)
    copy_public_files(folder)
    db = ROOT / 'backend/src/main/resources/db'
    shutil.copy2(db / 'schema.sql', folder / 'database/schema.sql')
    shutil.copytree(db / 'migrations', folder / 'database/migrations')
    shutil.copy2(ROOT / 'docs/design/database.md', folder / 'database/database-guide.md')
    shutil.copy2(ROOT / 'docs/runbook.md', folder / 'database/runbook.md')
    (folder / 'evidence').mkdir()
    (folder / 'build').mkdir()


def extract(image: str, source: str, target: Path):
    name = 'oxstore-artifact-' + uuid.uuid4().hex[:10]
    command('docker', 'create', '--name', name, image)
    try:
        command('docker', 'cp', name + ':' + source, str(target))
    finally:
        command('docker', 'rm', name)


def export(folder: Path, save_images=True):
    if (folder / '.env').exists():
        raise ValueError('Runtime .env must never be included in the release')
    # Refresh selected public files after final documentation changes.
    copy_public_files(folder)
    if save_images:
        extract(IMAGES[0], '/app/app.jar', folder / 'build/shop-0.1.0.jar')
        dist = folder / 'build/frontend-dist'
        extract(IMAGES[1], '/usr/share/nginx/html', dist)
        with zipfile.ZipFile(folder / 'build/frontend-dist.zip', 'w', zipfile.ZIP_DEFLATED) as z:
            for f in sorted(dist.rglob('*')):
                if f.is_file():
                    z.write(f, f.relative_to(dist).as_posix())
        tar = folder / 'images.tar'
        command('docker', 'image', 'save', '-o', str(tar), *IMAGES)
        with tar.open('rb') as src, gzip.open(folder / 'images.tar.gz', 'wb', compresslevel=1) as dst:
            shutil.copyfileobj(src, dst, length=8 * 1024 * 1024)
        # A single archive produced above, resolved within the explicit bundle; no recursive removal.
        if tar.resolve().parent != folder.resolve():
            raise ValueError('Unexpected archive path')
        tar.unlink()
    images = []
    for tag in IMAGES:
        info = json.loads(command('docker', 'image', 'inspect', tag))[0]
        images.append({'tag': tag, 'id': info['Id'], 'repo_digests': info.get('RepoDigests', []),
                       'platform': info['Os'] + '/' + info['Architecture'], 'size': info['Size']})
    manifest = {'version': VERSION, 'created_at': datetime.now().astimezone().isoformat(),
                'repository': 'https://github.com/Wen5555/OxStore',
                'source_commit': command('git', '-C', str(ROOT), 'rev-parse', 'HEAD').strip(),
                # backend/ and frontend/ tree hashes identify the code inside the images independently of merge commits
                'source_trees': {name: command('git', '-C', str(ROOT), 'rev-parse', 'HEAD:' + name).strip()
                                 for name in ('backend', 'frontend')},
                'tracked_files_clean': not command('git', '-C', str(ROOT), 'status', '--porcelain', '--untracked-files=no').strip(),
                'docker_version': command('docker', 'version', '--format', '{{.Server.Version}}').strip(),
                'compose_version': command('docker', 'compose', 'version', '--short').strip(), 'images': images}
    (folder / 'manifest.json').write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding='utf-8')
    lines = []
    for file in sorted(folder.rglob('*')):
        if file.is_file() and file.name != 'SHA256SUMS':
            rel = file.relative_to(folder).as_posix()
            if file.name.startswith('.env') and file.name != '.env.example':
                raise ValueError('Unexpected runtime configuration')
            if file.suffix.lower() in FORBIDDEN_SUFFIXES or 'certs' in file.relative_to(folder).parts:
                raise ValueError('Private keys or certificates must never be included: ' + rel)
            with file.open('rb') as stream:
                digest = hashlib.file_digest(stream, 'sha256').hexdigest()
            lines.append(digest + '  ' + rel)
    # bytes, not write_text: text mode would turn LF into CRLF on Windows and break sha256sum -c on Linux
    (folder / 'SHA256SUMS').write_bytes(('\n'.join(lines) + '\n').encode('utf-8'))
    archive = folder.parent / (folder.name + '.zip')
    with zipfile.ZipFile(archive, 'w', zipfile.ZIP_DEFLATED, compresslevel=6) as z:
        for file in sorted(folder.rglob('*')):
            if file.is_file():
                rel = file.relative_to(folder.parent).as_posix()
                z.write(file, rel, compress_type=zipfile.ZIP_STORED if file.name.endswith(('.gz', '.zip', '.webm', '.mp4')) else zipfile.ZIP_DEFLATED)
    print(json.dumps({'archive': str(archive), 'bytes': archive.stat().st_size,
                      'sha256': hashlib.file_digest(archive.open('rb'), 'sha256').hexdigest()}, indent=2))


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('mode', choices=['prepare', 'export', 'finalize'])
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    if args.mode == 'prepare':
        prepare(args.output.resolve())
    else:
        export(args.output.resolve(), save_images=args.mode == 'export')
