"""Start a dedicated, empty QA emulator. Does not touch connected physical phones."""
from pathlib import Path
import argparse
import os
import subprocess

WORK = Path(r'C:\Users\11\AppData\Local\BuildTestArchive\Work\zhimo-build')
SDK = Path(os.environ.get('ANDROID_HOME', r'C:\Users\11\AppData\Local\SGMBuild\sdk'))
parser = argparse.ArgumentParser()
parser.add_argument('--api', type=int, choices=[26, 35], default=35)
parser.add_argument('--port', type=int, choices=range(5554, 5683, 2), metavar='EVEN_PORT')
args = parser.parse_args()
name = 'Zhimo_API' + str(args.api)
port = str(args.port or (5580 if args.api == 35 else 5582))
avds = WORK / 'avd'
device = avds / (name + '.avd')
device.mkdir(parents=True, exist_ok=True)
(avds / (name + '.ini')).write_text(f'avd.ini.encoding=UTF-8\npath={device}\ntarget=android-{args.api}\n', encoding='utf-8')
(device / 'config.ini').write_text(f'''AvdId={name}
avd.ini.displayname=Zhimo QA API {args.api}
abi.type=x86_64
hw.cpu.arch=x86_64
hw.cpu.ncore=4
hw.ramSize=2048
hw.lcd.width=1080
hw.lcd.height=2160
hw.lcd.density=420
hw.keyboard=yes
hw.gpu.enabled=yes
hw.gpu.mode=swiftshader_indirect
disk.dataPartition.size=3221225472
image.sysdir.1=system-images/android-{args.api}/default/x86_64/
tag.id=default
tag.display=Default
showDeviceFrame=no
PlayStore.enabled=false
''', encoding='utf-8')
env = os.environ.copy()
env.update(ANDROID_AVD_HOME=str(avds), ANDROID_HOME=str(SDK), ANDROID_SDK_ROOT=str(SDK))
output = (WORK / ('emulator-' + port + '.stdout.log')).open('w')
errors = (WORK / ('emulator-' + port + '.stderr.log')).open('w')
process = subprocess.Popen([str(SDK / 'emulator/emulator.exe'), '-avd', name, '-port', port,
        '-no-window', '-no-audio', '-no-snapshot', '-no-boot-anim', '-gpu', 'swiftshader_indirect'],
        env=env, stdout=output, stderr=errors, creationflags=subprocess.CREATE_NO_WINDOW if os.name == 'nt' else 0)
print(f'Isolated emulator PID {process.pid}; ADB serial emulator-{port}')
