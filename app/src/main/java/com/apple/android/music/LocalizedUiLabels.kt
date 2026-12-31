package com.apple.android.music

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource

/** Static app-label mapping only. Do not pass song names, lyrics, or server-provided text. */
internal fun localizedLabelId(label: String): Int? = when (label) {
    "COUI模糊效果" -> R.string.localized_4d36acf16156
    "ColorOS流体" -> R.string.localized_3625e37e9955
    "ColorOS锁屏岛歌词（试验性）" -> R.string.coloros_island_experimental
    "UI样式" -> R.string.localized_ff2347ed4de2
    "iOS液态玻璃（试验性）" -> R.string.localized_a5e1ab84cd0e
    "三行歌词预览" -> R.string.localized_15b8203518be
    "上一曲" -> R.string.localized_eecdc85924d6
    "上一页" -> R.string.ui_previous_page
    "上传 / 发送" -> R.string.localized_291ac45957c0
    "上移" -> R.string.localized_f853a70b1204
    "下一曲" -> R.string.localized_33aaf56b23a8
    "下一曲播放" -> R.string.localized_2f036df5b0b6
    "下一页" -> R.string.ui_next_page
    "下移" -> R.string.localized_e75e8b4e5c97
    "下载" -> R.string.localized_4673a2306165
    "下载 / 接收" -> R.string.localized_c459bec54c27
    "下载任务" -> R.string.localized_ea215a153743
    "下载文件" -> R.string.localized_3926d1bb98be
    "下载设置" -> R.string.localized_f988df886e7d
    "下载路径" -> R.string.localized_84a96891f215
    "不透明度" -> R.string.color_opacity
    "与其他应用同时播放" -> R.string.localized_4dac3da42780
    "专辑" -> R.string.localized_9e070772b185
    "专辑数" -> R.string.localized_daa7c51c6e69
    "个人云盘" -> R.string.localized_8eb0006a84a5
    "中级" -> R.string.sheet_intermediate
    "主控已开启；新设备需确认加入" -> R.string.localized_8bc0eda00578
    "主控拒绝了加入申请" -> R.string.localized_8be12cfa28c4
    "主题设置" -> R.string.theme_settings
    "主题颜色" -> R.string.theme_color_title
    "交互与布局" -> R.string.localized_e19085a2c763
    "亮色" -> R.string.localized_300cb577254e
    "仍然启用" -> R.string.localized_8294534820a3
    "从手机壁纸取色" -> R.string.theme_wallpaper
    "优先全景声" -> R.string.localized_6932716b57d7
    "优先翻译" -> R.string.localized_982e064f50f4
    "会员到期时间" -> R.string.localized_2bd13e4b38d4
    "位于播放页时屏幕常亮" -> R.string.localized_82627227bca7
    "低频力度" -> R.string.localized_28252d0eac20
    "保存" -> R.string.ui_save
    "保存名称" -> R.string.localized_a759dd2529f1
    "保留当前数据" -> R.string.localized_c97e824df555
    "保留缓存" -> R.string.localized_55606421ad4a
    "停止检查" -> R.string.localized_d4708fd98d91
    "停止识曲" -> R.string.localized_6efae586a38f
    "允许播放试听片段" -> R.string.localized_f6b7ed124ddd
    "允许计费网络预加载" -> R.string.localized_270fe2493e14
    "免责声明" -> R.string.localized_280af617c87f
    "全局实时备份同步" -> R.string.localized_89cd0529e354
    "全局界面缩放设置" -> R.string.localized_c50367982094
    "全局运行日志" -> R.string.localized_21b6266e093c
    "全屏播放" -> R.string.mv_fullscreen
    "全平台听歌记录" -> R.string.localized_2b82ecf3b574
    "全网" -> R.string.localized_53f392015e15
    "全部" -> R.string.localized_5c55a67935af
    "全部保留" -> R.string.localized_d72d91f375d6
    "公告" -> R.string.localized_069c0ecbf898
    "共享使用统计" -> R.string.localized_8e589e251b96
    "关于软件" -> R.string.localized_8745995bee00
    "关闭" -> R.string.ui_close
    "关闭提示" -> R.string.localized_d301bc125833
    "关闭睡眠定时" -> R.string.localized_3354fbdfa79a
    "关闭窗口" -> R.string.lan_close
    "写入歌词罗马音" -> R.string.localized_55722a68df91
    "写入歌词翻译" -> R.string.localized_21a2aa7b1310
    "切换" -> R.string.localized_eff514b8b83f
    "切换为全网搜索" -> R.string.localized_519898e491b1
    "列表循环" -> R.string.localized_2fe0943eacb3
    "创建" -> R.string.localized_cde2cd071d25
    "创建并添加" -> R.string.localized_1cc9fca9c823
    "创建房间失败，请检查网络权限或 6767 端口" -> R.string.localized_900af58bf91a
    "删除" -> R.string.localized_2f9daa828907
    "删除已保存账号" -> R.string.localized_67d4f4c650ef
    "删除选中" -> R.string.localized_469f67cf665e
    "删除选中歌曲" -> R.string.localized_988e38fa7561
    "删除音源" -> R.string.localized_4e1d4a5f34fa
    "刷新" -> R.string.localized_aee887434131
    "刷新下载列表" -> R.string.localized_27f3be58e9ff
    "刷新二维码" -> R.string.ui_refresh_qr
    "刷新云盘" -> R.string.localized_8cc73b9061ea
    "刷新会员权益" -> R.string.localized_61374f47621c
    "刷新使用量" -> R.string.localized_c0bb785f323e
    "刷新字幕" -> R.string.localized_043d8210793e
    "刷新推荐" -> R.string.localized_a7510bbf3755
    "刷新率" -> R.string.localized_f48164ea8a34
    "刷新离线歌曲" -> R.string.localized_1e0a5a676e58
    "刷歌" -> R.string.nav_brush
    "刷歌来源" -> R.string.localized_5bcf711ab8ca
    "刷歌模式" -> R.string.localized_74c1caf728a1
    "刷歌歌词动画" -> R.string.localized_2844ed5281cb
    "前一天" -> R.string.localized_8b0f9494ec48
    "副歌进度标记" -> R.string.localized_035197b44c30
    "加入队列" -> R.string.localized_bc3b684c04f8
    "加载失败，请检查网络或账号后重试" -> R.string.localized_cfc2d2784520
    "加载更多" -> R.string.localized_af90a08fec8e
    "加载更多专辑" -> R.string.localized_b731aa8c5ab4
    "加载更多推荐" -> R.string.localized_b4bd0d98eccb
    "加载更多歌曲" -> R.string.localized_27a18de4256b
    "动态 EQ" -> R.string.localized_76a5ee79d922
    "匹配其他平台" -> R.string.localized_f9cab9cea98b
    "十段均衡器" -> R.string.localized_622297532c5a
    "十段均衡器预设" -> R.string.localized_51c4f52888cb
    "协议与声明" -> R.string.localized_b66cea98fd55
    "单曲循环" -> R.string.localized_8cde791504d2
    "单行歌词" -> R.string.localized_6e6e4295c028
    "历史版本" -> R.string.localized_6fd29579ab66
    "历史领取记录" -> R.string.localized_3183931ae349
    "原文" -> R.string.localized_354b28c85333
    "原版厂商音效" -> R.string.localized_4de29ecff19d
    "发送" -> R.string.ui_send
    "取消" -> R.string.ui_cancel
    "取消全部选择" -> R.string.localized_6dd5d86fd3b1
    "取消收藏" -> R.string.localized_dca60869e7d2
    "取消收藏歌单" -> R.string.localized_099d2ad2f90b
    "取消验证" -> R.string.localized_11228b61c529
    "吉他" -> R.string.sheet_guitar
    "同一局域网内由主控确认加入。仅共享你有权共享的音频；网络、缓冲及音频设备可能造成偏差。" -> R.string.lan_note
    "同意并启用" -> R.string.localized_f1bff7d64d8e
    "同播共享" -> R.string.lan_listen
    "同步播放记录" -> R.string.localized_3edcb7ddb313
    "同步状态" -> R.string.localized_2f377a471581
    "同步连接失败" -> R.string.localized_7fbd1b128299
    "后一天" -> R.string.localized_af19ac0d4d33
    "听歌数量" -> R.string.localized_72d14937a939
    "听歌时间分布" -> R.string.localized_baac81339c7c
    "听歌统计" -> R.string.listening_stats
    "听歌识曲" -> R.string.localized_5e30d1ad8dee
    "启动与播放" -> R.string.localized_c8c236b2df53
    "启动软件时自动播放" -> R.string.localized_7c24c7ed5b26
    "启用 Monet 颜色" -> R.string.theme_monet
    "启用色散" -> R.string.localized_330231ada04d
    "响应速度" -> R.string.localized_a0de029b3d98
    "哔哩哔哩" -> R.string.localized_cfc3d445066f
    "唱片墙" -> R.string.localized_dec62fe9ef9b
    "回到当前歌词" -> R.string.localized_fdbca70be239
    "在此歌单内搜索" -> R.string.localized_02d61e45fb16
    "在浏览器打开原文" -> R.string.localized_8b581a0d0f0f
    "在线立即更新" -> R.string.localized_dcc24c4f71b7
    "基础" -> R.string.sheet_basic
    "备份目录" -> R.string.localized_eee8cdd42c28
    "备份管理" -> R.string.localized_3244c8e6eee2
    "外观与配色" -> R.string.appearance_colors
    "天空蓝" -> R.string.theme_blue
    "奶龙黄" -> R.string.theme_nailong
    "媒体控制按钮" -> R.string.localized_7e3d7eceec1c
    "存储空间管理" -> R.string.localized_932af9034f8f
    "完成" -> R.string.ui_done
    "导入与导出" -> R.string.localized_81cc56ea756d
    "导入单曲" -> R.string.localized_8ec294e6510a
    "导入在线歌单" -> R.string.localized_b0e5f80c8626
    "导入备份文件" -> R.string.localized_41cddefef86f
    "导入整个文件夹" -> R.string.localized_f567300719f0
    "导出备份文件" -> R.string.localized_ef279a36a535
    "导出日志" -> R.string.localized_b8f32d284848
    "导出运行日志（TXT）" -> R.string.localized_461c4a73a7cc
    "封面动态取色" -> R.string.localized_10c9eb7d4fd1
    "封面动态背景" -> R.string.localized_876f9197d585
    "封面取色" -> R.string.localized_6bf5f76bbc74
    "小米超级岛歌词（试验性）" -> R.string.xiaomi_island_experimental
    "尚有部分界面仅提供简体中文" -> R.string.locale_partial_note
    "尤克里里" -> R.string.sheet_ukulele
    "展开" -> R.string.localized_00bd3960fea8
    "展开播放页" -> R.string.localized_934bc7ab7328
    "展开选项" -> R.string.localized_22baf5d89ca4
    "展示设置" -> R.string.localized_7ce72c08ff9c
    "已关闭" -> R.string.localized_6744b4c6a9aa
    "已加入同播" -> R.string.localized_50fd879ae8d7
    "已导入歌单" -> R.string.localized_6b122f95be7b
    "已开启" -> R.string.localized_8a4ef3e48e4e
    "已断开主控" -> R.string.localized_bd8bf1e018d5
    "已选择" -> R.string.ui_selected
    "帮我挑一首" -> R.string.localized_84aefabdd66a
    "平台热搜" -> R.string.localized_4da1686a9f7d
    "应用" -> R.string.localized_63c73c4730f4
    "应用主题颜色" -> R.string.theme_apply
    "应用刷新率" -> R.string.localized_747782c51d79
    "应用缩放" -> R.string.localized_2617b70da6ca
    "开发者" -> R.string.localized_38084d301e3f
    "开启睡眠定时" -> R.string.localized_1d36692bafdb
    "开始检查" -> R.string.localized_3c852b2cfc18
    "开源协议" -> R.string.localized_ef9454bff0b4
    "当前会员" -> R.string.localized_e343e01751e6
    "当前处于“同播共享”模式，如需播放请先退出该模式" -> R.string.lan_guest_blocked
    "当前账号" -> R.string.localized_1bb1e785ad5a
    "当前页面" -> R.string.localized_9e3af30a80b7
    "总流量" -> R.string.localized_dbc503758f6c
    "恢复向导" -> R.string.localized_418946984f16
    "恢复默认" -> R.string.localized_ba2e93e73037
    "恢复默认备份目录" -> R.string.localized_fb8e9612483c
    "恢复默认显示设置" -> R.string.localized_0a4531376140
    "恢复默认背景" -> R.string.localized_a8afbf3fdf71
    "恢复默认路径" -> R.string.localized_e083670d03d2
    "成绩单" -> R.string.localized_5cd8128610d9
    "我的" -> R.string.nav_mine
    "我的下载" -> R.string.localized_dda549f51f44
    "我的唱片墙" -> R.string.localized_944427c9f0fb
    "我的收藏" -> R.string.localized_9385bfefca58
    "打开歌单" -> R.string.ui_open_playlist
    "打开系统设置" -> R.string.localized_0407dbdaf0dd
    "扫码使用网页播放器" -> R.string.lan_scan_qr
    "拒绝" -> R.string.lan_reject
    "按资源选择" -> R.string.localized_18824aca3db9
    "授权访问局域网" -> R.string.lan_permission
    "接收" -> R.string.localized_6e684586884e
    "搜索" -> R.string.nav_search
    "搜索历史" -> R.string.localized_f244a2842f42
    "搜索设置" -> R.string.localized_2874151bd36b
    "播放" -> R.string.localized_c3396195e91c
    "播放 MV" -> R.string.localized_933db4270d76
    "播放专辑曲目" -> R.string.localized_d9bcf3883aa7
    "播放全部" -> R.string.ui_play_all
    "播放历史" -> R.string.localized_426744e26e7e
    "播放已加载歌曲" -> R.string.localized_7a1d48afaf52
    "播放设置" -> R.string.playback_settings
    "播放队列" -> R.string.ui_play_queue
    "支持我们" -> R.string.localized_02ccd4a93f7b
    "收藏" -> R.string.localized_60a53514eb92
    "收藏歌单" -> R.string.localized_22b0c438bdf8
    "收起" -> R.string.localized_afd4b783536b
    "效果强度" -> R.string.localized_5b315ccf90ea
    "效果预览" -> R.string.localized_e8bd157d8b8e
    "数据与软件" -> R.string.localized_f60059e4e849
    "整首试听" -> R.string.localized_c0ec13ea7fc9
    "文件命名格式" -> R.string.localized_8f4258e64b1a
    "新建本地歌单" -> R.string.localized_fce1289543d0
    "新建歌单" -> R.string.localized_13eeeadb23fb
    "新歌单名称" -> R.string.localized_fe4bd55648e5
    "无法发现局域网设备，请检查网络及权限" -> R.string.localized_cb74d27b4355
    "无法取得音频焦点" -> R.string.localized_f467530187a7
    "无法启动同播播放服务" -> R.string.localized_62ed448fa9fd
    "时长未知" -> R.string.localized_68d816633537
    "明暗外观" -> R.string.localized_3a983954d6e8
    "显示与兼容性" -> R.string.localized_71ada8e3122b
    "显示剩余播放时间" -> R.string.localized_d82b6e54ddf7
    "显示历史搜索记录" -> R.string.localized_5d205859b9a2
    "显示桌面歌词" -> R.string.localized_67468245f872
    "显示歌词罗马音" -> R.string.localized_33651f725204
    "显示歌词翻译" -> R.string.localized_aa7b37bb1a9d
    "显示热门搜索" -> R.string.localized_1adecc4c29b7
    "显示蓝牙歌词（完整）" -> R.string.localized_5da65c5b825c
    "暂停" -> R.string.localized_8d12fc0d4eb2
    "暂无下载任务" -> R.string.localized_a760b56a062a
    "暂无可加入的主控设备" -> R.string.lan_no_host
    "暂无字幕" -> R.string.localized_bb3cd0b953c1
    "暂无已核验记录" -> R.string.localized_574217bbbcd8
    "暂无收藏歌曲" -> R.string.localized_0848cc3315bf
    "暂无最近搜索" -> R.string.localized_e38a84eb40e0
    "暂无歌曲" -> R.string.ui_no_songs
    "暂无评论" -> R.string.ui_no_comments
    "暂无试听记录" -> R.string.localized_5690380387dc
    "暂无该类型的曲谱" -> R.string.sheet_empty
    "暗色" -> R.string.localized_29edc1452eff
    "曲谱" -> R.string.localized_47bdbb72a13b
    "曲谱加载中…" -> R.string.sheet_loading
    "更多" -> R.string.localized_38844b135cf7
    "更新歌单内容" -> R.string.localized_176b4850b966
    "更新说明" -> R.string.localized_0ff983ee831d
    "最新" -> R.string.localized_569af1a47dbd
    "最近搜索" -> R.string.localized_3b5ac9baaaae
    "最近核验" -> R.string.localized_0da94a2d1ce4
    "有效播放次数" -> R.string.localized_1ff8a4d967d6
    "期望音质" -> R.string.localized_6826848d93f9
    "未找到匹配的软件功能" -> R.string.localized_0c62a14332d5
    "未找到匹配的酷狗歌曲，请检查歌名或歌手后重试" -> R.string.localized_af58e75ea3e8
    "本地" -> R.string.localized_bf4ad761840f
    "本地数据" -> R.string.localized_cb6c4f771fa9
    "本地歌单" -> R.string.localized_a7e5c897344d
    "查看专辑" -> R.string.localized_9c04bd399c35
    "查看唱片" -> R.string.localized_b4d9ce81fdf4
    "查看歌手" -> R.string.localized_2e6b0e7bdd97
    "查看运行日志" -> R.string.localized_f89c1ac122d2
    "桌面歌词设置" -> R.string.localized_7a3462be10f5
    "模糊" -> R.string.localized_36bab7a3de7f
    "橙色" -> R.string.localized_aa1e899dd357
    "欢迎使用NLmusic" -> R.string.localized_7c3736400286
    "歌单" -> R.string.localized_473e57b72072
    "歌单快捷操作" -> R.string.localized_8f9944f25bc4
    "歌手" -> R.string.localized_cfb624b8a25b
    "歌曲" -> R.string.localized_e470074a673c
    "歌曲数" -> R.string.localized_524e757c92fc
    "歌词" -> R.string.localized_9dbfa9b42bb3
    "歌词与显示" -> R.string.localized_00e98721a651
    "歌词主题色" -> R.string.localized_c42b0ad7e246
    "歌词内容" -> R.string.localized_40457dfc0d5d
    "歌词切换动画" -> R.string.localized_b02c4e2c13f4
    "歌词动画" -> R.string.localized_cf89c68b5f69
    "歌词垂直对齐方式" -> R.string.localized_6163b6924f65
    "歌词将在播放后显示" -> R.string.localized_127c1ad0dff4
    "歌词布局" -> R.string.localized_8250f9af451f
    "歌词推送" -> R.string.localized_547bdea07f8d
    "歌词文件" -> R.string.localized_006d30a619e8
    "歌词来源" -> R.string.localized_a0a01cc0db95
    "歌词水平对齐方式" -> R.string.localized_aa0a72216c2b
    "歌词设置" -> R.string.localized_13c2f86425fa
    "正在创建房间…" -> R.string.localized_1ed371120875
    "正在加载…" -> R.string.localized_21bd738e0d71
    "正在加载官方谱面…" -> R.string.sheet_render_loading
    "正在搜索…" -> R.string.localized_c37059a3d9df
    "正在播放" -> R.string.ui_now_playing
    "正在聆听…" -> R.string.localized_fbaee7900ba7
    "正在获取 MV 播放地址…" -> R.string.mv_loading
    "正在获取推荐…" -> R.string.localized_a12579bed6d1
    "正在获取更多推荐…" -> R.string.localized_f34e6d9fbf22
    "正在识别…" -> R.string.localized_660640f5b06f
    "正在连接主控…" -> R.string.localized_c60a90558bc0
    "每日推荐" -> R.string.localized_b8169ba39af1
    "沉浸式播放器" -> R.string.localized_d2598dc08bfe
    "沉浸式高对比度控件" -> R.string.localized_57c15a41c730
    "没有后续歌曲" -> R.string.localized_c27806e1c202
    "没有识别到歌曲" -> R.string.localized_ae4e46e021c0
    "液态玻璃折射（实验性）" -> R.string.localized_59b84f948744
    "液态玻璃通透性" -> R.string.localized_519ace7fb6f4
    "添加" -> R.string.localized_7a8a11ead507
    "添加到歌单" -> R.string.localized_cc143006b20d
    "添加到试听列表" -> R.string.localized_7826865027de
    "添加我的收藏" -> R.string.localized_bdb49f284ace
    "添加或导入自定义音源" -> R.string.localized_425f3be1edc1
    "清晰" -> R.string.localized_fa60eff03e42
    "清理缓存资源" -> R.string.localized_c3204944de85
    "清空历史运行日志" -> R.string.localized_c756fe2c3033
    "清空搜索" -> R.string.localized_b6f00afa6537
    "清空搜索历史" -> R.string.localized_02c0ab8fbd15
    "清除" -> R.string.localized_bce2377283c2
    "滑块" -> R.string.color_sliders
    "点按震动触感反馈" -> R.string.localized_56105334d28d
    "热门" -> R.string.localized_cdc394e2e036
    "状态请求缺失率不是实际网络丢包率；RTT 不是单程或声音延迟。" -> R.string.lan_metrics_note
    "猜你喜欢" -> R.string.localized_85a913c6a681
    "环境流体动画" -> R.string.localized_54c57e032046
    "用户自定义音源" -> R.string.localized_f2002bbe3b85
    "申请加入同播" -> R.string.lan_join
    "界面语言" -> R.string.interface_language
    "确定" -> R.string.ui_ok
    "确认删除" -> R.string.ui_confirm_delete
    "确认加入" -> R.string.lan_approve
    "确认合并" -> R.string.localized_06669a1ab0c7
    "确认恢复" -> R.string.localized_51e44d56ec90
    "确认清理" -> R.string.localized_7ba2d6728fe2
    "移除" -> R.string.localized_6135d4159e89
    "移除歌单" -> R.string.localized_02d13b7e5d24
    "稍后处理" -> R.string.localized_bf639a51feec
    "立即备份" -> R.string.localized_e5c63ce7ffb9
    "立即播放" -> R.string.localized_79aaf3909d9f
    "第三方音源网络防护" -> R.string.localized_12e7cd36decd
    "等待主控确认申请…" -> R.string.localized_0857496f9334
    "简谱" -> R.string.sheet_numbered
    "粉丝数" -> R.string.localized_4032a00e50c8
    "系统自动" -> R.string.localized_ccc7d7c559b7
    "系统要求" -> R.string.localized_21adc2232f75
    "紫色" -> R.string.localized_2ed9c6fabac2
    "红色" -> R.string.localized_789f61dbfcc7
    "继续启动" -> R.string.localized_7d8d7ebcfe76
    "继续播放" -> R.string.ui_continue_playing
    "绿色" -> R.string.localized_30c83dc25b12
    "缓存与预加载" -> R.string.localized_4dba39866b76
    "缓存容量上限" -> R.string.localized_aa673a81e6ab
    "网易云音乐云盘" -> R.string.localized_f9731c14985c
    "网络用量统计" -> R.string.localized_148554e08380
    "罗马音优先" -> R.string.localized_32c5286a6f46
    "罗马音歌词" -> R.string.localized_efb1c09baf81
    "翻译优先" -> R.string.localized_fb5ce92c3657
    "翻译歌词" -> R.string.localized_ff07bd42279f
    "联系方式" -> R.string.localized_323a881ebd47
    "背景模糊度" -> R.string.localized_1aafab281170
    "自动" -> R.string.ui_auto
    "自动选择" -> R.string.localized_db9773faa309
    "自动降低下载音质" -> R.string.localized_f5d3ad6c8ac5
    "自动随机切换" -> R.string.localized_e75b24e2a67f
    "自定义" -> R.string.theme_custom
    "自由拖动排序" -> R.string.localized_66a27f71556c
    "自适应音频音效" -> R.string.localized_3991af33ad34
    "色卡" -> R.string.color_grid
    "色谱" -> R.string.color_spectrum
    "艺人百科" -> R.string.localized_2d0329d5d572
    "蓝牙耳机断连时自动暂停播放" -> R.string.localized_923fef96e649
    "蓝色" -> R.string.localized_67035e6b7f82
    "虚拟低频" -> R.string.localized_24fffe5fb995
    "解析测速" -> R.string.localized_3adeeec93585
    "记住播放进度" -> R.string.localized_cab2355fdc1a
    "设为主控设备" -> R.string.lan_host
    "设备兼容性" -> R.string.localized_2702af3a68f5
    "设备地址无效" -> R.string.localized_8bd2fb150e56
    "设备空间使用情况" -> R.string.localized_8dea8872e1f7
    "设置" -> R.string.nav_settings
    "评论" -> R.string.localized_6849b8254d20
    "请输入 #RRGGBB 格式的强调色" -> R.string.theme_hex_hint
    "谱面无法加载，请检查网络或平台访问权限" -> R.string.sheet_render_error
    "账号" -> R.string.localized_311bb313fdec
    "账号设置" -> R.string.localized_5ce662ac8d87
    "资源缓存" -> R.string.localized_786910188ba9
    "跟随系统" -> R.string.locale_system
    "软件信息" -> R.string.localized_0fe8acdee57b
    "软件名称" -> R.string.localized_e3b6ede11afc
    "软件版本" -> R.string.localized_5a24344c1448
    "输入设置名称或关键词搜索软件功能" -> R.string.localized_980d2b3ad76d
    "输出罗马音" -> R.string.localized_b6691a1083d0
    "输出翻译歌词" -> R.string.localized_d9abc390f696
    "边听边存" -> R.string.localized_d6593f3c54da
    "运行诊断" -> R.string.localized_538e74207183
    "返回" -> R.string.localized_572cf45ba436
    "返回 MV 列表" -> R.string.mv_back
    "返回上一级" -> R.string.localized_2bab713fde4e
    "返回曲谱列表" -> R.string.sheet_back
    "返回更多" -> R.string.localized_a102afade131
    "返回歌手主页" -> R.string.localized_0ff15760960b
    "返回歌曲列表" -> R.string.localized_959e0ed39476
    "返回选歌" -> R.string.lan_back
    "进度条光束" -> R.string.localized_dfce2c3d0c3f
    "进阶" -> R.string.sheet_advanced
    "连接失败，请检查局域网权限" -> R.string.localized_785d49e3e31d
    "连续听歌天数" -> R.string.localized_134406236653
    "退出全屏" -> R.string.mv_exit_fullscreen
    "退出同播" -> R.string.lan_leave
    "选择一首歌曲开始播放" -> R.string.localized_6f8cb395a31e
    "选择单个备份文件" -> R.string.localized_2fba9df4a000
    "选择本地音频片段" -> R.string.localized_fae177d99de2
    "选择音乐平台" -> R.string.localized_62067fcea9b9
    "通知授权" -> R.string.localized_6dfd9883ec6d
    "酷安绿" -> R.string.theme_green
    "酷狗音乐云盘" -> R.string.localized_28928e9be2d5
    "重命名" -> R.string.localized_0d0cbac2eee5
    "重新加载" -> R.string.ui_reload
    "重新发现设备" -> R.string.lan_discover
    "重新检测" -> R.string.localized_a13550662fea
    "重置十段均衡器" -> R.string.localized_4fb51ebaf71e
    "重置预设" -> R.string.localized_a34c0c86fc7f
    "重试" -> R.string.ui_retry
    "重试下载" -> R.string.localized_87dd9db3387c
    "钢琴" -> R.string.sheet_piano
    "锁定歌词窗口" -> R.string.localized_8838f6b476db
    "闪退日志" -> R.string.localized_d5c9776ea0ba
    "附加选项" -> R.string.localized_caeae79bda30
    "随机播放" -> R.string.localized_f34b7ce61098
    "隐私政策" -> R.string.localized_e464b41fd5c4
    "音乐封面" -> R.string.localized_f2c991f6ad8a
    "音乐平台账号" -> R.string.localized_eb9bf303554a
    "音乐平台账号歌单" -> R.string.localized_9f542e4c696d
    "音乐榜单" -> R.string.localized_dce12ccce691
    "音源设置" -> R.string.localized_8f3cd7fc844c
    "音质检测" -> R.string.localized_d5d5d2b15144
    "音频与设备" -> R.string.localized_82a80286c403
    "音频焦点已丢失" -> R.string.localized_a74016904c7d
    "页面背景" -> R.string.localized_c3c6107cf5f5
    "顺序播放" -> R.string.localized_5bbcac595bc6
    "预加载下一首" -> R.string.localized_879c818506c8
    "预测性返回手势（试验性）" -> R.string.localized_7622761b77a7
    "颜色来源" -> R.string.localized_afa47d443488
    "颜色选择器" -> R.string.theme_color_spectrum
    "首页" -> R.string.nav_home
    "马达强度" -> R.string.localized_3fcf683ba9ee
    "马达驱动" -> R.string.localized_e86a30d64303
    "麦克风识曲" -> R.string.localized_bfb60b5a84eb
    "默认" -> R.string.localized_844b8cc8dff7
    "默认白色" -> R.string.theme_white
    "登录态由 Android Keystore 加密保存在本机，不写入备份、日志或 Git。平台会话失效后需重新授权。" -> R.string.ui_audit_003ec7471010
    "切换至 " -> R.string.ui_audit_f682cd084851
    "退出并清除所有哔哩哔哩账号" -> R.string.ui_audit_ae03bb23edf4
    "网易云任务" -> R.string.ui_audit_81a7c7739157
    "汽水天天送会员" -> R.string.ui_audit_9edb58a7ff3d
    "汽水播放签名器" -> R.string.ui_audit_29673febfa8f
    "关闭签名器" -> R.string.ui_audit_71c2417cd089
    "同意并扫码" -> R.string.ui_audit_6d1c093ca6d1
    "仅扫码，不启用签名器" -> R.string.ui_audit_e801aba7e15f
    "复制本次登录诊断" -> R.string.ui_audit_8d9293d78b74
    "继续授权将使用本次扫码确认的 QQ 音乐账号，读取你的账号资料、歌单及听歌排行；凭证仅保存在本机。" -> R.string.ui_audit_cef48c129a8f
    "确认继续授权" -> R.string.ui_audit_052af12a2e97
    "检测到连续启动中断。已关闭自定义开屏动画和液态玻璃。为避免反复闪退，暂不自动加载复杂界面。" -> R.string.ui_audit_9b63f35605a3
    "建议使用 adb logcat 导出闪退原因；不会清除歌单、收藏或音源设置。" -> R.string.ui_audit_ba3a672ee08f
    "尝试进入兼容界面" -> R.string.ui_audit_8b7082b185df
    "本地设置初始化异常，请导出 Logcat 日志排查。音乐数据未被清除。" -> R.string.ui_audit_46afa0dc2cf7
    "播放器初始化异常，请导出 Logcat 日志排查。" -> R.string.ui_audit_b617c42a3149
    "应用初始化失败。请导出启动日志；本地歌单和账号未被清除。" -> R.string.ui_audit_1e3d25e4977d
    "正在校验并恢复…" -> R.string.ui_audit_74a56ecf95ea
    "请选择设备已支持的歌词协议。Lyricon / SuperLyric 需要对应接收端；LyricInfo 通过系统媒体会话提供歌词。" -> R.string.ui_audit_d980eab47f9f
    "ColorOSBridge 兼容字段" -> R.string.ui_audit_e5c7e28beaaf
    "听歌场景" -> R.string.ui_audit_d91ffb87fe65
    "正在获取汽水场景推荐…" -> R.string.ui_audit_e594a0b7985d
    "音乐排行榜" -> R.string.ui_audit_c2c2b02885d5
    "CD 唱片架" -> R.string.ui_audit_b8d70f719b55
    "可先加载更多歌曲，再继续选择。" -> R.string.ui_audit_00cac249d7d6
    "试听列表最多保留 100 首，请减少本次选择数量" -> R.string.ui_audit_44257d6a6682
    "复制选中歌曲到其他本地歌单" -> R.string.ui_audit_197f0f516f95
    "歌曲排序" -> R.string.ui_audit_4abdef1f2424
    "次级排序" -> R.string.ui_audit_c935e4c0dbfa
    "当前按已加载歌曲排序，加载更多后自动重新排序" -> R.string.ui_audit_5a064d2bfb2a
    "歌曲列表" -> R.string.ui_audit_bddc2e5c320e
    "收藏或导入歌单后，将在此显示封面流" -> R.string.ui_audit_be16f7aadb22
    "我的歌单" -> R.string.ui_audit_c2dd14825672
    "收藏歌单或排行榜后，会显示在这里" -> R.string.ui_audit_2daf9f9d094c
    "试听列表" -> R.string.ui_audit_d6cabce99666
    "悬浮底栏标签显示方式" -> R.string.ui_audit_d438ed8e274d
    "设备不支持 COUI 模糊所需的运行时着色器，当前使用原生兼容材质。" -> R.string.ui_audit_f1fa16ef24ee
    "连续异常退出或安全标记不可用，已暂停自动重试以避免循环闪退。可手动重试，也可关闭模糊效果。" -> R.string.ui_audit_8eb447073bca
    "当前使用原生兼容材质，前台空闲时每隔 5 秒尝试恢复 COUI 模糊效果。" -> R.string.ui_audit_d9e4d995f898
    "下次启动重新尝试完整视觉效果" -> R.string.ui_audit_05e884d4603f
    "上次首屏或开屏动画没有完成，已启用稳定启动模式：关闭自定义开屏动画和玻璃采样。不会自动重试，音乐数据不会被清除。" -> R.string.ui_audit_6244810f12d2
    "检测到上次液态玻璃运行可能异常退出，已自动切换 Glasmio 兼容材质，不会自动反复重试。需要时可通过上方开关手动重新开启。" -> R.string.ui_audit_dd2a86721753
    "边听边存存储上限" -> R.string.ui_audit_c3e19025714a
    "歌曲衔接" -> R.string.ui_audit_e6ee09e560c4
    "播放器样式" -> R.string.ui_audit_519eeb294714
    "默认搜索范围" -> R.string.ui_audit_3ed65480c7a1
    "iOS液态玻璃UI样式目前仍处于测试阶段、页面仍存在卡顿掉帧、显示异常等现象，如有介意请勿启用。" -> R.string.ui_audit_89f1499b3c55
    "我已了解风险，仍要启用" -> R.string.ui_audit_02e85408d8c1
    "恢复默认 20 GB" -> R.string.ui_audit_2912f3fec856
    "恢复默认（90%）" -> R.string.ui_audit_234ba762819a
    "蜂窝网络" -> R.string.ui_audit_2d05ff08f511
    "计费网络／个人热点" -> R.string.ui_audit_d65b7290465f
    "其他非计费网络" -> R.string.ui_audit_dea1b876aeb2
    "Android 按当前网络传输类型及计费属性选择音质；无法可靠识别 Mac 或热点宿主品牌。切换网络不停止当前歌曲。" -> R.string.ui_audit_4c1173e0ff39
    "歌单搜索结果" -> R.string.ui_audit_739dee18e6da
    "默认下载音质" -> R.string.ui_audit_8a9f6ff62653
    "Android 13 及以上使用系统下载目录（Download）及其子目录。仅下载拥有授权的音频；开启自动降低下载音质后，仅在本次任务内依次尝试更低档位，不更改默认音质或切换音源。关闭时严格使用所选音质。" -> R.string.ui_audit_884b8c3a8d8b
    "写入歌曲标签（标题、歌手、专辑）" -> R.string.ui_audit_46501417ae9d
    "下载后写入专辑图片（如果可用）" -> R.string.ui_audit_7570751f17d7
    "下载后写入歌词（如果可用）" -> R.string.ui_audit_8cdc43f39203
    "写入增强歌词信息" -> R.string.ui_audit_1b64b7920368
    "部分音频格式不支持某些标签。写入失败会保留原始音频并提示；音质以音源实际提供为准。" -> R.string.ui_audit_d4482954ec26
    "预览：" -> R.string.ui_audit_e628f1c80e48
    "最近7日用量趋势" -> R.string.ui_audit_7a6f1c89ebc9
    "统计图样式" -> R.string.ui_audit_d0a8e811a7f0
    "最近7日（含今天） · 系统 UID 历史统计" -> R.string.ui_audit_cf6ee7e76e71
    "● 移动数据" -> R.string.ui_audit_6adfd59bde21
    "此区间暂无本机每日采样记录" -> R.string.ui_audit_75457643d643
    "部分网络数据不可读取，柱体仅显示已知用量。" -> R.string.ui_audit_296e8a6534e7
    "点击图表或日期箭头查看当天数据。柱体为两种网络各自的发送与接收总量；灰线或折线断点表示数据不完整。不与本地 UID 增量重复相加。" -> R.string.ui_audit_56bbf9d9ae56
    "字号、歌词颜色和翻译设置沿用播放页；刷歌动画单独保存。" -> R.string.ui_audit_c386f2f831a6
    "已收录专辑" -> R.string.ui_audit_a09ce0bd5b66
    "专辑曲目" -> R.string.ui_audit_29e2d4d46346
    "自定义已播放歌词颜色" -> R.string.ui_audit_994c58a6073c
    "未播放的歌词的颜色" -> R.string.ui_audit_0fd86cf84658
    "自定义未播放歌词颜色" -> R.string.ui_audit_4bc1d54f42bc
    "歌词字体大小" -> R.string.ui_audit_438d48d41b25
    "窗口百分比宽度" -> R.string.ui_audit_78fd51da72c6
    "最大行数" -> R.string.ui_audit_eda53a9cf5c1
    "歌词字体透明度" -> R.string.ui_audit_2143cfc46233
    "尚未授予悬浮窗权限。点击“显示桌面歌词”后，将前往系统设置完成授权。部分品牌还需要开启“显示在其他应用上层”。" -> R.string.ui_audit_846719d043a7
    "请先播放一首歌曲，再设置该录音版本的时间偏移。" -> R.string.ui_audit_57e6901eea2a
    "时间偏移（仅此歌曲）" -> R.string.ui_audit_cb20c6f0848b
    "提前0.1秒" -> R.string.ui_audit_897921afc4ca
    "延后0.1秒" -> R.string.ui_audit_7dfd2e715a41
    "请输入 -60000 至 60000 的整数" -> R.string.ui_audit_6aa2dfc5f2a2
    "动画速度" -> R.string.ui_audit_27f40db6d3e4
    "动画强度" -> R.string.ui_audit_90e5c5a4a6a4
    "公共歌词与封面补全" -> R.string.ui_audit_2f02e33e3f76
    "请输入 1–200 之间的整数" -> R.string.ui_audit_0e22d79f6286
    "歌词模糊虚化设置" -> R.string.ui_audit_e8944761da5a
    "未播放歌词虚化" -> R.string.ui_audit_9e6c240670b9
    "开始日期（年-月-日）" -> R.string.ui_audit_372898adc113
    "结束日期（含当天）" -> R.string.ui_audit_e102f6ddfbb2
    "查询指定区间" -> R.string.ui_audit_05f55e754750
    "正在读取系统流量统计…" -> R.string.ui_audit_957c1aa3312c
    "请选择有效日期区间后查询" -> R.string.ui_audit_8b1cccfa6928
    "仅统计本应用 UID 的系统网络用量（包含前后台发送与接收）。系统保留周期、统计分桶、VPN 和厂商限制会影响历史完整性；不可读取不会显示为 0。实时累计从本版本首次有效采样起记录全部网络的 UID 增量，跨日间隔归入后一日；不与系统历史重复相加，不能追溯旧版本数据。" -> R.string.ui_audit_8bd229b080a8
    "长按右侧拖动柄，上下移动歌曲。保存后使用默认排序播放。" -> R.string.ui_audit_f10d88414c34
    "正在读取完整本地歌单…" -> R.string.ui_audit_46b815463a3a
    "每一首，都留下聆听的痕迹" -> R.string.ui_audit_8634eeda617e
    "本机时长为实际收听；云端近期记录、排行次数单独标注，不重复相加。平台未提供的历史与时长不会编造。" -> R.string.ui_audit_c3527ce3fe94
    "正在读取本地听歌记录…" -> R.string.ui_audit_f83c559d319a
    "本机实际累计听歌时长" -> R.string.ui_audit_36f243220efd
    "有效听过的不同歌曲" -> R.string.ui_audit_b75bb3ba6fb9
    "每日听歌趋势 · 最近 14 天" -> R.string.ui_audit_a998603a0631
    "听歌日历 · 最近 16 周" -> R.string.ui_audit_6c8a8cba250b
    "颜色越深，代表当天听歌时间越长" -> R.string.ui_audit_6ff25c7138f5
    "少" -> R.string.ui_audit_62f99c9a0c50
    "多" -> R.string.ui_audit_1940119f0571
    "全平台听歌记录排行 · TOP 10" -> R.string.ui_audit_e7bee55b4335
    "还没有有效播放记录" -> R.string.ui_audit_1e8ab7915a86
    "本机最爱歌手榜 · TOP 10" -> R.string.ui_audit_80056f05f300
    "统计基于实际播放时长；暂停、缓冲、拖动进度条不会累计时长。歌曲听满 30 秒（短歌按一半时长，至少 5 秒）计为一次有效播放。数据仅存储在设备本地，可随备份文件导出。" -> R.string.ui_audit_d9cf8a253348
    "音乐、歌单及素材缓存" -> R.string.ui_audit_d93593bfd80c
    "已播放及预取音频片段" -> R.string.ui_audit_4e0493f29b5c
    "已访问歌单详情" -> R.string.ui_audit_da705ec70dd8
    "临时 UI 素材" -> R.string.ui_audit_0b079e2a937b
    "已缓存的网络歌曲、歌单、封面与歌词按最近使用情况自动淘汰。音频按歌曲归组，保留不同编码/链接的实际字节边界；历史未识别片段集中展示。选中一组会删除该组已列出的资源。Android 系统可能主动回收缓存。本地导入、收藏、备份及听歌记录不受影响。" -> R.string.ui_audit_999f23c64bc4
    "音色方向" -> R.string.ui_audit_9e96fa20c813
    "马达驱动模式" -> R.string.ui_audit_0d6a46829042
    "自适应音效由 PCM 软件处理，厂商授权音效仍独立校验。暂停、静音、停止及不支持振动的设备不会持续驱动马达。" -> R.string.ui_audit_8a025e2077db
    "屏幕刷新率与应用渲染帧率分别测量。实际表现受系统、省电和温控策略限制。" -> R.string.ui_audit_e175ca803825
    "自动签到领取概念版 VIP" -> R.string.ui_audit_1dbf4b02a467
    "业务线 VIP" -> R.string.ui_audit_a4de88c484b4
    "签到由酷狗服务端核验。概念版会员资格、有效期及领取结果以官方记录为准。" -> R.string.ui_audit_af9545e9e592
    "请登录、启用酷狗音乐账号，并打开云盘显示。" -> R.string.ui_audit_9dedf133eb50
    "启用小米超级岛歌词" -> R.string.ui_audit_300bef0d2f59
    "系统通知与超级岛设置" -> R.string.ui_audit_a48a27b4feff
    "显示左侧封面" -> R.string.ui_audit_6f193b0b651a
    "长歌词滚动" -> R.string.ui_audit_fe82361f6afd
    "歌词强调色" -> R.string.ui_audit_c18537ee9b86
    "进度条使用强调色" -> R.string.ui_audit_659b37bb99b3
    "点击超级岛" -> R.string.ui_audit_a48a041c8d78
    "系统分享歌词" -> R.string.ui_audit_8c1bbe9ed716
    "暂停后消失时间" -> R.string.ui_audit_d0a75c5177ec
    "不需要 Root。部分 HyperOS 版本限制第三方焦点通知，请在系统设置授权；不自动更改系统服务或网络规则。" -> R.string.ui_audit_292d50faf10c
    "启用 ColorOS 锁屏岛歌词" -> R.string.ui_audit_3ae95983c9b7
    "此模式不修改系统数据库、白名单或系统 UI。需固件本身允许接收第三方歌词；无法确认时请通过锁屏实际测试。" -> R.string.ui_audit_78e766f3c516
    "NLmusic · 闪退报告" -> R.string.ui_audit_bc8a5f258aab
    "检测到上次异常退出。报告仅保存在本机；可导出供分析，不会自动上传。" -> R.string.ui_audit_fd765e40d277
    "汽水音乐 · 官方安全验证" -> R.string.ui_audit_2a8d11a1f3f9
    "返回并检查登录状态" -> R.string.ui_audit_ef8706240c54
    "重新加载验证页面" -> R.string.ui_audit_d86cc5ed4ec9
    "请先返回账号设置，登录并启用网易云音乐账号。" -> R.string.ui_audit_49d3cf9e1dda
    "自动签到按账号和任务分别授权，默认关闭，仅在应用前台使用时尝试。签到日期以北京时间为准。会员、音乐人任务需要对应平台资格；不模拟听歌、不代做其他任务。" -> R.string.ui_audit_7444b31b0a49
    "请登录并启用网易云音乐账号。" -> R.string.ui_audit_0c40b4ee7467
    "此页仅同步并展示个人云盘歌曲与文件信息，不上传、删除或下载云盘文件，也不会向其他音源发送私有歌曲编号。" -> R.string.ui_audit_a595fe212c16
    "试听结束自动下一首" -> R.string.ui_audit_619d71252e69
    "当前试听方式" -> R.string.ui_audit_6947f4dee265
    "悬浮窗已开启，切换到音乐应用后点击悬浮窗的开始识曲。" -> R.string.ui_audit_c3795fb2d1fb
    "网易云和酷狗两个通道同时查询" -> R.string.ui_audit_8cfc230620b2
    "系统混音受设备限制；录制授权只能采集允许捕获的音频。悬浮窗需单独授权。" -> R.string.ui_audit_df33ae463612
    "恢复当前动画默认配置" -> R.string.ui_audit_6a2271e6a8fe
    "保留当前数据并开始同步" -> R.string.ui_audit_9f4a44b484aa
    "v5 备份包含收藏、历史、歌单、搜索历史、听歌统计、优选音源以及主题、显示、歌词、刷歌、排序、下载等可移植个性化设置。不包含音频文件、缓存、账号凭据、音源脚本或系统授权。v1–v4 仍可恢复，旧版缺少的设置不会覆盖当前设置。" -> R.string.ui_audit_c195a2349dc0
    "授权旧备份目录（SAF）" -> R.string.ui_audit_5912604125e5
    "检查当前目录历史版本" -> R.string.ui_audit_8486359fd45b
    "放弃恢复日志" -> R.string.ui_audit_3889fc002653
    "目录中没有可识别的历史版本。" -> R.string.ui_audit_0695ee421ff7
    "全网音乐 · 用心聆听" -> R.string.ui_audit_8cfa4a3ddc3f
    "本软件由 酷安@nailongooo 开发，ChatGPT 辅助生成代码。非官方音乐客户端；请尊重音乐平台及版权所有者的合法权益。" -> R.string.ui_audit_2edbc1394794
    "来源：NLmusic官网" -> R.string.ui_audit_227d36d47780
    "正在获取开源协议…" -> R.string.ui_audit_4e89a30225c3
    "测试会消耗网络流量，每档最多读取 128 KiB 音频样本，另有搜索和解析请求；建议连接 Wi-Fi。测速包含连接时间，档位以实际音频头核验为准。" -> R.string.ui_audit_4a7178911618
    "已下载歌曲" -> R.string.ui_audit_03a898f30b19
    "智能离线" -> R.string.ui_audit_2543b3c2d29c
    "当前无可用网络，显示本地下载、边听边存和完整缓存。网络恢复后自动返回首页。" -> R.string.ui_audit_2c98badf6b75
    "没有可用离线音频，请联网后下载或导入本地歌曲。" -> R.string.ui_audit_81b828970e0d
    "活动和资格由汽水平台决定。接口拒绝时请在官方客户端完成，NLmusic 不模拟听歌任务。" -> R.string.ui_audit_9d717eb726fd
    "设备不满足 ARM64 / 4KiB 内存页条件；为防止原版厂商库崩溃，保留原始音频。" -> R.string.ui_audit_5f1cf229ef1d
    "会员音效先核验对应账号权益，再按需获取官方 DTS、Plus 模型及 Livehouse 配置并校验缓存；网易云智能音效按当前歌曲匹配。下载失败不会绕过权益或伪造音效。" -> R.string.ui_audit_2687a509ff9f
    "导入原版授权资源 ZIP" -> R.string.ui_audit_550b46acf9f2
    "自动延长到整首歌播完" -> R.string.ui_audit_2c05fd6aeef0
    "安装包所在目录：手机内部存储 / Download" -> R.string.ui_audit_02a781633066
    "提交系统安装" -> R.string.ui_audit_38d9881602cb
    "继续确认安装" -> R.string.ui_audit_8e6bfe413387
    "采用其他方式打开" -> R.string.ui_audit_697fbbb91c4f
    else -> null
}
internal fun localizeLabel(context: Context, label: String): String =
    localizedLabelId(label)?.let { context.getString(it) } ?: label

@Composable
internal fun localizedLabel(label: String): String {
    val id = localizedLabelId(label)
    return if (id != null) stringResource(id) else label
}
