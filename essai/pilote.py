import subprocess,re,time,sys,html,os
D='captures'; os.makedirs(D,exist_ok=True); n=[0]
PK='com.svaug.veillegif'
def sh(c): return subprocess.run(['adb','shell',c],capture_output=True,text=True,timeout=60).stdout
def snap(nom):
    n[0]+=1; f=f'{D}/{n[0]:02d}-{nom}.png'
    open(f,'wb').write(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout); print('capture',f,flush=True)
def ui():
    sh('uiautomator dump /sdcard/u.xml'); return sh('cat /sdcard/u.xml')
def find(t):
    for m in re.finditer(r'<node [^>]*>',ui()):
        x=html.unescape(m[0])
        if re.search(r'(text|content-desc)="[^"]*'+re.escape(t),x):
            a=list(map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',x).groups())); return (a[0]+a[2])//2,(a[1]+a[3])//2
def tap(t,essais=6):
    for _ in range(essais):
        p=find(t)
        if p: sh(f'input tap {p[0]} {p[1]}'); print('touche',t,p,flush=True); time.sleep(1.8); return True
        time.sleep(1.5)
    print('INTROUVABLE',t,flush=True); snap('introuvable'); return False
def swipe(): sh('input swipe 540 1900 540 500 350'); time.sleep(1.2)
def back(): sh('input keyevent 4'); time.sleep(1.2)
def ver(): return re.findall(r'versionName=(\S+)',sh(f'dumpsys package {PK}'))[:1]
sh('wm size 1080x2400; wm density 420; settings put system font_scale 1.0')
launch=lambda:(sh(f'am start -n {PK}/.MainActivity'),time.sleep(9))
def install(f): print(subprocess.run(['adb','install','-r',f],capture_output=True,text=True).stdout)
install('old.apk'); launch(); snap('accueil-maj')
tap('filtre') if False else None
p=find('min  ') or find('▾')
if p: sh(f'input tap {p[0]} {p[1]}'); time.sleep(2)
snap('filtre'); swipe(); snap('filtre-bas'); back()
tap('Signaler une sortie'); snap('signaler')
sh('input tap 500 %d'%((find('Ex. :') or (0,1800))[1])); time.sleep(2); snap('signaler-clavier'); back(); back()
tap('Demander une id'); snap('ia-sans-cle'); tap('Plus tard') 
p=find('À l\'affiche')
if p: sh(f'input tap {p[0]+200} {p[1]+200}'); time.sleep(3); snap('fiche'); back()
tap('Réglages'); time.sleep(2); snap('reglages-1'); 
for i in range(2,6): swipe(); snap(f'reglages-{i}')
back(); print('AVANT',ver())
tap('Mettre à jour'); snap('autorisation'); tap('Continuer'); snap('reglage-android')
tap('Allow from this source') ; time.sleep(1); snap('autorise')
back(); 
for i in range(4): snap(f'installation-{i}')
time.sleep(12); snap('apres'); print('APRES',ver()); print('AU PREMIER PLAN',[l for l in sh('dumpsys activity activities').splitlines() if 'ResumedActivity' in l][:2])
x=ui()
for b in ('Update','Mettre à jour'):
    if 'packageinstaller' in x and find(b): tap(b); time.sleep(10); snap('confirme'); print('APRES CONFIRMATION',ver()); break
launch(); snap('rouverte'); tap('Réglages'); time.sleep(4); snap('reglages-a-jour')
open(D+'/crash.txt','w').write(subprocess.run(['adb','logcat','-d','-b','crash'],capture_output=True,text=True).stdout)
open(D+'/log.txt','w').write('\n'.join(l for l in subprocess.run(['adb','logcat','-d'],capture_output=True,text=True).stdout.splitlines() if 'veillegif' in l)[-30000:])
