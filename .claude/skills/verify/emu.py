"""模擬器操作工具：python -X utf8 emu.py setup | widget | rows
只用虛構歌曲；目標固定是 emulator-5590 的 LAB 版，不會碰到手機或別的模擬器。"""
import json, os, re, subprocess, sys, tempfile, time
ADB = os.environ.get('SF_ADB', 'D:/dev/scrcpy/adb.exe')
A = [ADB, '-s', 'emulator-5590']
P = 'tw.hoonsor.soundflow.lab'
HERE = os.path.dirname(os.path.abspath(__file__))
APK = os.path.join(HERE, '../../../app/build/outputs/apk/lab/debug/app-lab-debug.apk')
TMP = os.path.join(tempfile.gettempdir(), 'soundflow-verify'); os.makedirs(TMP, exist_ok=True)

def adb(*a): return subprocess.run(A + list(a), capture_output=True).stdout.decode('utf-8', 'replace')
def sh(c): return adb('shell', c)
def shot(n):
    p = os.path.join(TMP, n + '.png'); open(p, 'wb').write(subprocess.run(A + ['exec-out', 'screencap', '-p'], capture_output=True).stdout); print('截圖', p)
def nodes():
    x = ''
    for _ in range(4):
        x = sh('rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml >/dev/null 2>&1; cat /sdcard/u.xml 2>/dev/null')
        if '<node' in x: break
        time.sleep(1)
    out = []
    for m in re.finditer(r'<node [^>]*>', x):
        g = lambda k: (re.search(k + r'="([^"]*)"', m[0]) or [0, ''])[1]
        t = g('text') or g('content-desc')
        if t: out.append((t, list(map(int, re.findall(r'\d+', g('bounds'))))))
    return out
def tap(t, wait=1.2):
    c = [b for a, b in nodes() if t in a]
    if not c: sys.exit(f'找不到「{t}」')
    b = c[0]; sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(wait)
def rows(): return json.loads(sh(f'run-as {P} cat files/play_rows.json'))
def check(name, ok):
    print('通過' if ok else '失敗', name)
    if not ok: sys.exit(1)

def setup():
    while sh('getprop sys.boot_completed').strip() != '1': time.sleep(2)
    sh('am force-stop tw.hoonsor.pause.lab')   # 護眼提醒會蓋住畫面
    print(adb('install', '-r', '-g', APK).strip()[-20:])
    lib = json.load(open(os.path.join(HERE, 'seed_library.json'), encoding='utf-8'))
    dirs = list(dict.fromkeys(e['dir'] for e in lib['entries']))
    data = {'activeId': None, 'playing': False, 'duration': 0, 'rows': []}
    for i, d in enumerate(dirs):
        es = [e for e in lib['entries'] if e['dir'] == d]
        data['rows'].append({'id': f'r{i}', 'type': 'FOLDER', 'ref': f'content://seed/music|{d}', 'name': d, 'mode': 'ALL', 'trackId': es[0]['id'],
                             'title': es[0]['title'], 'index': 0, 'count': len(es), 'position': 84000 if d == '通勤' else 0})
    json.dump(data, open(f'{TMP}/play_rows.json', 'w', encoding='utf-8'), ensure_ascii=False)
    subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-f', 'lavfi', '-i', 'sine=frequency=330:duration=90', '-b:a', '64k', f'{TMP}/seed.mp3'], check=True)
    sh('rm -rf /data/local/tmp/sf; mkdir -p /data/local/tmp/sf')
    for f, t in ((f'{TMP}/play_rows.json', 'play_rows.json'), (os.path.join(HERE, 'seed_library.json'), 'local_library.json'), (f'{TMP}/seed.mp3', 'seed.mp3')): adb('push', f, '/data/local/tmp/sf/' + t)
    sh('chmod -R 755 /data/local/tmp/sf')
    print(sh(f"run-as {P} sh -c 'mkdir -p files; cp /data/local/tmp/sf/* files/; ls files'"))

def widget():
    """把播放列小工具放上桌面。長按選單很快會關，Widgets 直接點座標"""
    for _ in range(4):   # 剛開機時桌面還在忙，選單常開不起來
        sh('input keyevent HOME'); time.sleep(2); sh('input swipe 540 1150 540 1150 1200'); time.sleep(1.5); sh('input tap 680 755'); time.sleep(3)
        sh('input tap 540 450'); time.sleep(1.5); sh('input text LAB'); time.sleep(3)
        if any('SoundFlow LAB' in a for a, b in nodes()): break
        sh('input keyevent BACK'); time.sleep(3)
    tap('SoundFlow LAB', 2); sh('input keyevent 111'); time.sleep(1)
    c = []
    for _ in range(5):
        c = [b for a, b in nodes() if a == '播放列']
        if c and c[-1][1] < 2200: break
        sh('input swipe 540 1900 540 1000 500'); time.sleep(1.2)
    if not c: sys.exit('小工具清單找不到「播放列」')
    b = c[-1]; sh(f'input tap {(b[0]+b[2])//2} {b[1]-120}'); time.sleep(1.5); tap('Add', 3)
    home(); shot('widget')

def home():
    """回桌面並翻到小工具那一頁（第一頁放不下時會被放到後面）"""
    sh('input keyevent HOME'); time.sleep(1.5)
    for _ in range(4):
        if any('我的播放列' in a for a, b in nodes()): return
        sh('input swipe 900 1500 150 1500 200'); time.sleep(1.2)
    sys.exit('桌面上找不到播放列小工具')

def rows_test():
    """單曲重播、頭尾相接、三段切換；通勤列從第 84 秒開始，幾秒就會重播"""
    home(); tap('編輯與刪除列', 2); tap('通勤的播放模式'); check('切到單曲', rows()['rows'][0]['mode'] == 'ONE'); shot('edit')
    first = rows()['rows'][0]['trackId']; home(); tap('播放：通勤', 10); s = rows(); r = s['rows'][0]
    check('播完重播同一首', s['playing'] and r['trackId'] == first and r['position'] < 60000)
    tap('上一首：通勤', 2); check('第一首按上一首會到最後一首', rows()['rows'][0]['index'] == r['count'] - 1)
    tap('下一首：通勤', 2); check('最後一首按下一首會回第一首', rows()['rows'][0]['index'] == 0)
    tap('編輯與刪除列', 2); tap('通勤的播放模式'); check('切到隨機', rows()['rows'][0]['mode'] == 'SHUFFLE')
    tap('通勤的播放模式'); check('切回循環', rows()['rows'][0]['mode'] == 'ALL')

if __name__ == '__main__': {'setup': setup, 'widget': widget, 'rows': rows_test}[sys.argv[1]]()
