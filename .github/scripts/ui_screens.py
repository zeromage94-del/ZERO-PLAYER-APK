#!/usr/bin/env python3
"""Captura telas reais do app num emulador (CI) para revisão visual.

Instala o APK de debug, passa pelo onboarding tocando nos botões pela árvore do UI Automator,
abre um áudio local para mostrar o mini player e o player, e salva PNG + XML de cada etapa.
Só lê a interface: não altera dados do usuário (o emulador é descartável).
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

OUT = sys.argv[1] if len(sys.argv) > 1 else 'ui-shots'
PKG = os.environ.get('ZP_PKG', 'com.zeromage.zeroplayer.debug')
os.makedirs(OUT, exist_ok=True)
step = [0]


def adb(*args, check=False, out=False):
    r = subprocess.run(['adb', *args], capture_output=True)
    if check and r.returncode:
        raise SystemExit(r.stderr.decode(errors='ignore'))
    return r.stdout if out else r.stdout.decode(errors='ignore')


def shot(name):
    step[0] += 1
    base = os.path.join(OUT, f'{step[0]:02d}-{name}')
    with open(base + '.png', 'wb') as fh:
        fh.write(adb('exec-out', 'screencap', '-p', out=True))
    adb('shell', 'uiautomator', 'dump', '/sdcard/ui.xml')
    xml = adb('exec-out', 'cat', '/sdcard/ui.xml', out=True)
    with open(base + '.xml', 'wb') as fh:
        fh.write(xml)
    labels = []
    for n in nodes(xml):
        lab = (n.get('text') or n.get('content-desc') or '').strip()
        if lab and n.get('clickable') == 'true':
            labels.append(lab[:40])
    print('shot', base, 'clickable:', ' | '.join(labels[:40]), flush=True)
    return xml


def nodes(xml):
    try:
        root = ET.fromstring(xml)
    except ET.ParseError:
        return []
    return list(root.iter('node'))


def center(n):
    m = re.findall(r'\d+', n.get('bounds', ''))
    if len(m) != 4:
        return None
    x1, y1, x2, y2 = map(int, m)
    return (x1 + x2) // 2, (y1 + y2) // 2


def tap_text(xml, patterns):
    for n in nodes(xml):
        label = (n.get('text') or n.get('content-desc') or '').strip()
        if label and any(re.fullmatch(p, label, re.I) for p in patterns):
            c = center(n)
            if c:
                adb('shell', 'input', 'tap', str(c[0]), str(c[1]))
                print('tap', label, flush=True)
                return label
    return None


def settle(s=2.5):
    time.sleep(s)


apk = sys.argv[2]
adb('install', '-r', '-g', apk, check=True)
for perm in ('android.permission.READ_MEDIA_AUDIO', 'android.permission.POST_NOTIFICATIONS'):
    adb('shell', 'pm', 'grant', PKG, perm)
adb('shell', 'monkey', '-p', PKG, '-c', 'android.intent.category.LAUNCHER', '1')
settle(8)

ADVANCE = [r'(?:next|continue|continuar|pr[oó]ximo|avan[cç]ar|get started|come[cç]ar|done|concluir|'
           r'finish|finalizar|skip|pular|allow|permitir|ok|aceitar|accept|got it|entendi)']
for i in range(14):
    xml = shot(f'start-{i}')
    if not tap_text(xml, ADVANCE):
        break
    settle(2)

# telas principais pela barra de navegação (rótulos variam: tenta vários)
TABS = [('home', [r'home', r'in[ií]cio']), ('explore', [r'explore', r'explorar']),
        ('library', [r'library', r'biblioteca'])]
for name, pats in TABS:
    xml = shot(f'before-{name}')
    if tap_text(xml, pats):
        settle(3)
        shot(name)

# áudio local de teste: mini player e player expandido
adb('push', sys.argv[3], '/sdcard/Music/zp-test.flac')
adb('shell', 'am', 'start', '-a', 'android.intent.action.VIEW', '-t', 'audio/flac',
    '-d', 'file:///sdcard/Music/zp-test.flac', '-n', f'{PKG}/moe.rukamori.archivetune.MainActivity')
settle(6)
xml = shot('after-open-audio')
for pat in ([r'.*zp-test.*'], [r'.*mini.*'],):
    if tap_text(xml, pat):
        break
settle(3)
shot('player')
adb('shell', 'input', 'keyevent', 'KEYCODE_MEDIA_PAUSE')
settle(2)
shot('player-paused')
adb('shell', 'input', 'keyevent', 'BACK')
settle(2)
shot('after-back')
