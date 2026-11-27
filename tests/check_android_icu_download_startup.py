#!/usr/bin/env python3
"""Reproduce the previous crash's Android-style ICU regex syntax, without an APK.
Linux/macOS ICU may differ in version from an Android device; this is not a device test.
"""
import ctypes
import ctypes.util
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
APP = ROOT / "app/src/main/java/com/apple/android/music"
get = lambda name: (APP / name).read_text(encoding="utf-8")
config, models, main, guard, screens, wall, stats = map(get, [
    "SongDownloadConfig.kt", "MusicModels.kt", "MainActivity.kt", "AppStartupGuard.kt",
    "Screens.kt", "ListeningWallExporter.kt", "StatisticsAndStorageScreens.kt"])
patterns = re.findall(r'Regex\("""(.*?)"""', config, re.S)
assert r'\{(name|singer|album|source|id|quality)\}' in config
assert r'\{(name|singer|album|source|id|quality)}' not in config
assert r'\{name}' not in config
assert '("歌名" in template || "{name}" in template)' in config
assert 'private val downloadSettingsState by lazy {' in models
assert 'get() = downloadSettingsState.value' in models
assert 'downloadSettingsState.value = saved' in models
assert 'prepareDownloadIcuRepair(glassStore)' in main
assert 'DOWNLOAD_ICU_REPAIR to true, SAFE_MODE_LOCK to true' in guard
assert 'EMERGENCY_LOCK to null' in guard
assert 'catch (error: LinkageError)' in main
assert 'delay(5_000L)' in main and 'InteractionNetworkGate.awaitIdle()' in main
assert 'retryCoui = enabled' in screens
assert 'Semaphore(2)' in wall and 'slots.withPermit' in wall
assert 'wallLoaded || !wallVisible' in stats
assert 'val exportCovers = wallCovers' in stats
assert 'derivedStateOf { SongDownloads.task(song)?.active == true }' in screens
assert 'enabled = !downloading, size = 44.dp, sampleBackdrop = false' in screens
assert 'material = LocalCouiBlurEnabled.current && sampleBackdrop' in get("ColorOsWidgets.kt")
print("PASS startup, renderer, song row and deferred-resource source checks")

name = ctypes.util.find_library("icui18n")
if not name:
    print("SKIP actual ICU execution: install the ICU shared library to run this part")
else:
    lib = ctypes.CDLL(name)
    # Linux uses libicui18n.so.NN / uregex_open_NN. Other builds can use
    # either a version-suffixed or unversioned export.
    versions = re.findall(r'\d+', name)
    suffixes = ["_" + v for v in versions] + [""] + ["_" + str(v) for v in range(60, 100)]
    def symbol(base):
        for suffix in suffixes:
            try:
                return getattr(lib, base + suffix)
            except AttributeError:
                pass
        raise RuntimeError("ICU symbol not found: " + base)
    op = symbol("uregex_open")
    op.argtypes = [ctypes.POINTER(ctypes.c_uint16), ctypes.c_int32, ctypes.c_uint32,
                   ctypes.c_void_p, ctypes.POINTER(ctypes.c_int32)]
    op.restype = ctypes.c_void_p
    close = symbol("uregex_close")
    close.argtypes = [ctypes.c_void_p]
    set_text = symbol("uregex_setText")
    set_text.argtypes = [ctypes.c_void_p, ctypes.POINTER(ctypes.c_uint16), ctypes.c_int32,
                         ctypes.POINTER(ctypes.c_int32)]
    find = symbol("uregex_find")
    find.argtypes = [ctypes.c_void_p, ctypes.c_int32, ctypes.POINTER(ctypes.c_int32)]
    find.restype = ctypes.c_int8
    def buf(s):
        data = s.encode("utf-16-le")
        return (ctypes.c_uint16 * (len(data)//2)).from_buffer_copy(data)
    def check(pattern, sample=None):
        p = buf(pattern)
        err = ctypes.c_int32(0)
        h = op(p, len(p), 0, None, ctypes.byref(err))
        if not h:
            return err.value, None
        try:
            found = None
            if sample is not None:
                t = buf(sample)
                set_text(h, t, len(t), ctypes.byref(err))
                found = bool(find(h, 0, ctypes.byref(err)))
            return err.value, found
        finally:
            close(h)
    legacy = [r'\{(name|singer|album|source|id|quality)}|歌曲ID|歌名|歌手|专辑|音源|音质',
              r'歌名|\{name}']
    for p in legacy:
        code, _ = check(p)
        assert code > 0, (p, code)
        print(f"PASS reproduced old ICU syntax error {code}: {p}")
    for p in patterns:
        code, _ = check(p)
        assert code <= 0, (p, code)
    token = next(p for p in patterns if "(name|singer" in p)
    for sample in ["{name}", "{singer}", "{album}", "{source}", "{id}", "{quality}", "歌名", "歌手", "歌曲ID"]:
        assert check(token, sample) == (0, True), sample
    for sample in ["{unknown}", "name}", "{name", "普通文本"]:
        assert check(token, sample) == (0, False), sample
    print(f"PASS ICU {name}: {len(patterns)} fixed expressions compile, 13 token matching cases")
