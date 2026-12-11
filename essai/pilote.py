import subprocess,re,time,html,os
D='captures'; os.makedirs(D,exist_ok=True); n=[0]
PK='com.svaug.veillegif'
def sh(c): return subprocess.run(['adb','shell',c],capture_output=True,text=True,timeout=60).stdout
def snap(nom):
    n[0]+=1; f=f'{D}/{n[0]:02d}-{nom}.png'
    open(f,'wb').write(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout); print('capture',f,flush=True)
def ui(): sh('uiautomator dump /sdcard/u.xml'); return sh('cat /sdcard/u.xml')
def find(t):
    for m in re.finditer(r'<node [^>]*>',ui()):
        x=html.unescape(m[0])
        if re.search(r'(text|content-desc)="[^"]*'+re.escape(t),x):
            a=list(map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',x).groups())); return (a[0]+a[2])//2,(a[1]+a[3])//2
def anr():
    x=ui()
    if 'responding' in x:
        for m in re.finditer(r'<node [^>]*>',x):
            y=html.unescape(m[0])
            if 'text="Wait"' in y:
                a=list(map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',y).groups())); sh(f'input tap {(a[0]+a[2])//2} {(a[1]+a[3])//2}'); time.sleep(2); print('fenetre systeme ecartee',flush=True); return
def tap(t,essais=5):
    anr()
    for _ in range(essais):
        p=find(t)
        if p: sh(f'input tap {p[0]} {p[1]}'); print('touche',t,flush=True); time.sleep(2); return True
        time.sleep(1.5)
    print('INTROUVABLE',t,flush=True); snap('introuvable'); return False
def swipe(): sh('input swipe 540 1900 540 600 400'); time.sleep(1.5)
def back(): sh('input keyevent 4'); time.sleep(1.5)
sh('wm size 1080x2400; wm density 420; settings put global hide_error_dialogs 1')
print(subprocess.run(['adb','install','-r','app.apk'],capture_output=True,text=True).stdout)
sh(f'am start -n {PK}/.MainActivity')
for i in range(40):
    time.sleep(3); anr()
    if find('Demain') or find('Aujourd'): break
print('donnees', (i+1)*3, 's', flush=True); snap('accueil')
open(D+'/crash.txt','w').write(subprocess.run(['adb','logcat','-d','-b','crash'],capture_output=True,text=True).stdout)

open(D+'/log.txt','w').write('\n'.join(l for l in subprocess.run(['adb','logcat','-d'],capture_output=True,text=True).stdout.splitlines() if 'veillegif' in l or 'AndroidRuntime' in l)[-20000:])
