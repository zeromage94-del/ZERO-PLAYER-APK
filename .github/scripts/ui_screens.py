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
    png = adb('exec-out', 'screencap', '-p', out=True)
    if len(png) < 1000:
        print('shot', base, 'FALHOU (emulador sem resposta)', flush=True)
        return b''
    with open(base + '.png', 'wb') as fh:
        fh.write(png)
    adb('shell', 'uiautomator', 'dump', '/sdcard/ui.xml')
    xml = adb('exec-out', 'cat', '/sdcard/ui.xml', out=True)
    with open(base + '.xml', 'wb') as fh:
        fh.write(xml)
    labels = []
    for n in nodes(xml):
        lab = (n.get('text') or n.get('content-desc') or '').strip()
        if lab:
            labels.append(('*' if n.get('clickable') == 'true' else '') + lab[:40])
    print('shot', base, 'labels:', ' | '.join(labels[:50]), flush=True)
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


def norm(label):
    return re.sub(r'^[^\w]+|[^\w]+$', '', label.strip())


def tap_text(xml, patterns):
    for n in nodes(xml):
        label = norm(n.get('text') or n.get('content-desc') or '')
        if label and any(re.fullmatch(p, label, re.I) for p in patterns):
            c = center(n)
            if c:
                adb('shell', 'input', 'tap', str(c[0]), str(c[1]))
                print('tap', label, flush=True)
                return label
    return None


def dismiss_anr():
    # emulador sem GPU é lento: diálogos "não está respondendo" do sistema atrapalham as capturas
    for _ in range(3):
        adb('shell', 'uiautomator', 'dump', '/sdcard/ui.xml')
        xml = adb('exec-out', 'cat', '/sdcard/ui.xml', out=True)
        if b"isn't responding" not in xml and b'not responding' not in xml:
            return
        tap_text(xml, [r'wait', r'aguardar'])
        time.sleep(2)


def settle(s=2.5):
    time.sleep(s)
    dismiss_anr()


apk = sys.argv[2]
# o launcher do emulador (sem GPU) trava e cobre a tela com diálogos de ANR: o app é aberto direto,
# então o launcher não é necessário durante as capturas
adb('shell', 'settings', 'put', 'global', 'hide_error_dialogs', '1')
adb('shell', 'pm', 'disable-user', '--user', '0', 'com.google.android.apps.nexuslauncher')
adb('shell', 'am', 'force-stop', 'com.google.android.apps.nexuslauncher')
adb('install', '-r', '-g', apk, check=True)
for perm in ('android.permission.READ_MEDIA_AUDIO', 'android.permission.POST_NOTIFICATIONS'):
    adb('shell', 'pm', 'grant', PKG, perm)
adb('shell', 'am', 'start', '-n', f'{PKG}/moe.rukamori.archivetune.MainActivity')
time.sleep(30)
settle(2)

ADVANCE = [r"(?:let'?s go|start listening|come[cç]ar a ouvir|vamos l[aá]|next|continue|continuar|pr[oó]ximo|avan[cç]ar|get started|come[cç]ar|done|concluir|"
           r'finish|finalizar|skip|pular|allow|permitir|ok|aceitar|accept|got it|entendi)']
for i in range(14):
    xml = shot(f'start-{i}')
    if not tap_text(xml, ADVANCE):
        break
    settle(2)

# telas principais pela barra de navegação (rótulos variam: tenta vários)
TABS = [('home', [r'home', r'in[ií]cio']), ('explore', [r'explore', r'explorar']),
        ('library', [r'library', r'biblioteca'])]
time.sleep(10)   # abertura (splash) do app termina antes das abas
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
for pat in ([r'.*zp-test.*', r'faixa de teste'], [r'mini album art'],):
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

# playlist real (YouTube Music, tela inicial): toca, abre o player e confere que o tempo avança
adb('shell', 'input', 'keyevent', 'KEYCODE_MEDIA_STOP')
xml = shot('real-before-home')
tap_text(xml, [r'home', r'in[ií]cio'])
settle(4)
xml = shot('real-home')
if tap_text(xml, [r'play', r'tocar', r'reproduzir']):
    settle(15)
    xml = shot('real-after-play')
    tap_text(xml, [r'mini album art'])
    settle(4)


def times(xml):
    return [n.get('text') for n in nodes(xml) if re.fullmatch(r'\d+:\d\d', (n.get('text') or '').strip())]


a = times(shot('real-player'))
time.sleep(8)
b = times(shot('real-player-later'))
print('REAL_PLAYBACK', 'avançou' if a and b and a[0] != b[0] else 'NAO avançou', a, b, flush=True)
