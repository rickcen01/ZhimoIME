"""Package an audited APK and complete sources; retain previous delivered releases."""
from pathlib import Path
import hashlib
import json
import re
import shutil
import zipfile
from build_config import ROOT, VERSION, APK_NAME, UPDATER_NAME

DEST = ROOT.parents[1] / '10_交付'
APK = ROOT / 'dist' / APK_NAME

def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()

audit = json.loads((ROOT / 'docs/apk-audit.json').read_text(encoding='utf-8'))
assert audit['sha256'] == digest(APK), 'APK changed since the package audit'
core = (ROOT / 'docs' / f'core-tests-{VERSION}.txt').read_text(encoding='utf-8')
core_count = int(re.search(r'PASS (\d+) core assertions', core)[1])
assert core_count >= 76
reports = []
for serial, api in [('emulator-5580', 35), ('emulator-5582', 26)]:
    report = json.loads((ROOT / 'docs' / f'verification-{VERSION}-{serial}' / 'results.json').read_text(encoding='utf-8'))
    assert report['engineAssertions'] >= 140 and report['uiScenarios'] >= 33 and report['privacyStorageAudit'] and report['cursorTransitions'] == 15
    assert report['apkSha256'] == audit['sha256'] and report['androidApi'] == api
    reports.append(report)
evaluation = json.loads((ROOT / 'docs' / f'evaluation-{VERSION}-emulator-5580.json').read_text(encoding='utf-8'))
assert evaluation['apkSha256'] == audit['sha256'] and evaluation['cases'] == 98
upgrade = json.loads((ROOT / 'docs' / f'upgrade-{VERSION}.json').read_text(encoding='utf-8'))
assert upgrade['apkSha256'] == audit['sha256'] and upgrade['passed'] and upgrade['to'] == VERSION
live = json.loads((ROOT / 'docs' / f'live-hotwords-{VERSION}.json').read_text(encoding='utf-8'))
assert live['apkSha256'] == audit['sha256'] and live['updaterSha256'] == audit['updaterSha256']
assert live['actualDownload'] and live['offlineCommit'] and live['scheduledRefresh']
updater = ROOT / 'dist' / UPDATER_NAME
assert digest(updater) == audit['updaterSha256']
feed = json.loads((ROOT / 'updates/android.json').read_text(encoding='utf-8'))
assert feed['versionName'] == VERSION
assert feed['keyboard']['sha256'] == audit['sha256'] and feed['updater']['sha256'] == audit['updaterSha256']
for record in reports:
    result = ROOT / 'docs' / f"software-update-{VERSION}-{record['serial']}-loopback.json"
    software = json.loads(result.read_text(encoding='utf-8'))
    assert software['sha256'] == {APK_NAME: audit['sha256'], UPDATER_NAME: audit['updaterSha256']}
    assert all(software[key] for key in ('corruptDownloadRejected', 'sourceConsent', 'cancelAndRetry', 'keyboardUpdated', 'updaterUpdated'))
groups = evaluation['groups']
typo_names = ['typo','substitution','omission','extra','sentence-errors','T9-errors','T9-error-lock']
typo_total, before, after = (sum(groups[name][metric] for name in typo_names)
                             for metric in ['cases','nativeTop5','enhancedTop5'])
clean = groups['full']

DEST.mkdir(parents=True, exist_ok=True)
delivered_apk = DEST / APK_NAME
shutil.copy2(APK, delivered_apk)
delivered_updater = DEST / UPDATER_NAME
shutil.copy2(updater, delivered_updater)
source = DEST / f'ZhimoIME-{VERSION}-source.zip'
excluded_dirs = {'dist', '.git', '.gradle', '.cxx', '.idea', '__pycache__', 'build'}
excluded_suffixes = {'.p12', '.jks', '.keystore', '.log', '.pyc'}
with zipfile.ZipFile(source, 'w', compression=zipfile.ZIP_DEFLATED, compresslevel=6) as bundle:
    for path in sorted(ROOT.rglob('*')):
        relative = path.relative_to(ROOT)
        if not path.is_file() or any(part in excluded_dirs for part in relative.parts):
            continue
        if path.suffix in excluded_suffixes or path.name in {'local.properties', 'qa-failure.png', 'ui-test-results.json'}:
            continue
        info = zipfile.ZipInfo('ZhimoIME/' + relative.as_posix(), date_time=(1980, 1, 1, 0, 0, 0))
        info.create_system = 3
        info.compress_type = zipfile.ZIP_DEFLATED
        info.external_attr = (0o755 if path.name == 'gradlew' else 0o644) << 16
        bundle.writestr(info, path.read_bytes())
with zipfile.ZipFile(source) as bundle:
    assert bundle.testzip() is None
    names = bundle.namelist()
    for required in ['README.md', 'LICENSE', 'version.properties', 'app/src/main/AndroidManifest.xml',
                     'docs/VERIFICATION.md', 'updater/src/main/AndroidManifest.xml', 'app/src/main/assets/hotword-readings.tsv.gz', 'third_party/sime/save/sime.dict', 'third_party/ncnn/LICENSE.txt']:
        assert 'ZhimoIME/' + required in names
    assert not any(name.endswith(tuple(excluded_suffixes)) for name in names)
assert digest(delivered_apk) == audit['sha256']
notes = DEST / f'安装与交付说明-{VERSION}.txt'
notes.write_text(f'''知墨输入法 Android {VERSION}

适用于 Android 8.0 及以上的 64 位 ARM 手机，另含 x86_64 模拟器版本。

安装与升级
1. 安装 {APK_NAME}。已安装旧版知墨的设备可覆盖安装来保留加密记忆，卸载会清除应用数据。
2. 首次安装时按主页提示在系统中启用并切换到知墨。
3. 如需一键软件更新或抖音热词，再安装 {UPDATER_NAME}。打开知墨的「热词词库与更新 → 联网更新抖音热词 → 立即下载并应用」。自动更新默认关闭，可选择约每六小时下载一次。
4. 在主页打开「软件更新」，有新版时点「一键更新」，按 Android 提示允许该来源并确认安装。可选的每日检查只查询版本。
5. 全拼、简拼和九宫格可选带「·热」的候选。可在设置里查看来源、采集时间和条数，也可从文件导入。网络更新失败会保留现有词包，七天后过期。

输入与记忆
- 全拼和九宫格联合按键错误代价与本地上下文，处理换位、错键、漏键、多键和部分多处误触。已锁定的九宫格音节受保护。
- 例如输入 nihoa、nihap 可找到「你好」，meiganxi 可找到「没关系」。带 ˇ 的词可点选上屏，点「原样」可提交实际按键。
- 撤销选词可恢复原编码并撤回相应学习。长按纠错候选可在当前应用隐藏这组纠错，在记忆库点「恢复候选」可重新显示。
- 主键盘不申请任何权限，密码、隐身及宿主要求禁止学习的输入框不读写个人记忆。个人记忆用 Android Keystore 和 AES-256-GCM 加密，不参与热词请求。
- 更新器使用独立 UID，从公开榜单来源下载热词，从本项目 GitHub 发布页下载签名 APK。来源方可见下载 IP、时间和统一客户端标记。默认源为社区整理的抖音热榜，榜单与实际平台之间可能有延迟。
- 可导入抖音开放平台授权导出的 JSON。实际官方 API 需要平台授予应用权限。

验证
- 核心断言 {core_count} 项。Android 8 与 Android 15 模拟器各通过 {reports[0]['engineAssertions']} 项引擎/存储断言、{reports[0]['uiScenarios']} 个真实编辑器与界面场景。
- 对实际 {upgrade['from']} APK 执行覆盖升级后，旧记忆、按键别名、选词计数及置顶状态均保留，可继续写入。
- {evaluation['cases']} 条原创固定样例中，{typo_total} 条误触在前五候选命中由 {before} 条升至 {after} 条；{clean['cases']} 条正常全拼的首选命中由 {clean['nativeTop1']} 条到 {clean['enhancedTop1']} 条。这是开发回归集，尚未进行独立人群准确率评测。
- 已测试从公开源下载、签名包间传递、飞行模式下热词上屏和由系统触发的定时更新。ARM64 已编译，真人长期使用与真机续航仍待验证。
- 两代 Android 模拟器均从软件更新按钮完成两个 APK 的系统覆盖安装，并验证了损坏下载被拒绝、取消安装后可重试。

文件
- {APK_NAME}  键盘主包
- {UPDATER_NAME}  可选联网热词更新器
- {source.name}  完整源码、模型、构建脚本、许可证和验证记录
- SHA256SUMS-{VERSION}.txt  文件摘要

源码工程采用 Apache-2.0，第三方沿用各自许可。本机交付采用开发证书。当前尚未发布到应用商店。
''', encoding='utf-8-sig')
latest_notes = DEST / '安装与交付说明.txt'
previous_notes = DEST / '安装与交付说明-0.1.0-alpha01.txt'
if latest_notes.exists() and not previous_notes.exists():
    old_text = latest_notes.read_text(encoding='utf-8-sig')
    if old_text.startswith('知墨输入法 Android 0.1.0-alpha01'):
        shutil.copy2(latest_notes, previous_notes)
shutil.copy2(notes, latest_notes)
checksums = '\n'.join(digest(p) + '  ' + p.name for p in [delivered_apk, delivered_updater, source, notes]) + '\n'
(DEST / f'SHA256SUMS-{VERSION}.txt').write_text(checksums, encoding='utf-8')
all_files = sorted([*DEST.glob('*.apk'), *DEST.glob('*-source.zip'), *DEST.glob('安装与交付说明*.txt')])
(DEST / 'SHA256SUMS.txt').write_text('\n'.join(digest(p) + '  ' + p.name for p in all_files) + '\n', encoding='utf-8')
print(json.dumps({'delivery': str(DEST), 'apkBytes': delivered_apk.stat().st_size,
                  'apkSha256': digest(delivered_apk), 'sourceBytes': source.stat().st_size,
                  'sourceSha256': digest(source)}, ensure_ascii=False, indent=2))
