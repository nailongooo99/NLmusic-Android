from pathlib import Path
p = Path('app/src/main/java/com/apple/android/music')
def read(name): return (p/name).read_text()
def check(name, cond):
    assert cond, name
    print('PASS',name)
u, chart, vault, session, tasks, screens, nav, main, mine, player = map(read, ['NetworkUsage.kt','DailyTrafficChart.kt','MusicAccounts.kt','NeteaseAccountSession.kt','NeteaseFeatures.kt','NeteaseFeatureScreens.kt','PageNavigation.kt','MainActivity.kt','Screens.kt','FullPlayer.kt'])
check('weekly range and fixed independent trend', '"week" to "本周"' in u and 'weekStart(currentDay)' in u and 'Release32FeaturePolicy.chartDays(Release33Policy.trendStart(today), today, 0)' in u and 'DailyChannelTraffic(w, m)' in u and 'NetworkTrafficLedger.total(context, first, last)' in u)
check('bar default and no paging', 'mutableStateOf(false)' in chart and 'chartDays(first, last, 0)' in chart and '上一组' not in chart and '不可读取' in chart and 'point.complete' in chart)
check('four real sign paths', all(x in tasks for x in ['/api/point/dailyTask','/api/pointmall/user/sign','/api/vip-center-bff/task/sign','/api/creator/user/access','put("type", 1)']))
check('real task progress endpoints', all(x in tasks for x in ['/api/v1/user/info','/api/usertool/task/list/all','/api/vipnewcenter/app/level/task/list','/api/nmusician/workbench/mission/cycle/list']))
check('account-scoped opt-in and foreground retry backoff', all(x in tasks for x in ['"$uid:${kind.name}:"','getBoolean(prefix(uid, kind) + "auto", false)','MusicRuntime.isForeground','30 * 60_000L','signedToday(uid, kind)','lock.withLock']))
check('authenticated transport and account recheck', all(x in session for x in ['https://music.163.com/weapi/','csrf_token','authenticatedCookie()','MusicSignatures.neteaseWeapi']) and all(x in tasks for x in ['checkOwner(owner)','verifiedSession(MusicAccountProvider.NETEASE) != owner.cookie','currentCoroutineContext().ensureActive()']))
check('cloud private paging and count', 'session.cloudPage(0, 1).total' in vault and '/api/v1/cloud/get' in tasks and 'simpleSong' in tasks and 'row.optLong("songId")' in tasks and 'vault.ownsNetease(owner)' in screens and 'distinctBy { it.id }' in screens and 'requestedOffset = nextOffset' in screens)
check('task and cloud navigation with back route', all(x in main for x in ['musicBackSecondary(secondary)','NeteaseTasksScreen(','NeteaseCloudScreen(','neteaseCloudAvailable = neteaseOwnerId != null']) and '"neteaseTasks" -> "accounts"' in nav and '"neteaseTasks" -> "网易云任务"' in nav and '"neteaseCloud" -> "网易云音乐云盘"' in nav and 'if (neteaseCloudAvailable)' in mine)
check('new pages use existing Glasmio COUI wrapper components', all(x in screens for x in ['AppGroupedList','AppListRow','AppSwitchPreference','AppPreferenceGroupTitle','LargeTitle','AppButton']))
check('landscape edge bands before half-screen fallback', player.index('landscapePlayer && !split -> Column') < player.index('split || (wide && !pureLyrics) ->') and 'landscapeHeader()\n                            lyricPanel(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 4.dp))\n                            landscapeBottom()' in player and 'delay(3_000)' in player and 'safeDrawingPadding()' in player)
check('build configuration retained', 'android.enableR8.fullMode=true' in Path('gradle.properties').read_text() and all(x in Path('app/build.gradle.kts').read_text() for x in ['minSdk = 33','applicationId = "com.apple.android.music"','isMinifyEnabled = true','isShrinkResources = true']))
