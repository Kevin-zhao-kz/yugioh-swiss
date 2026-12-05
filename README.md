# 游戏王瑞士轮比赛 App — 项目存档

- 包名：com.yugioh.swiss
- 当前版本：v1.2（versionCode 3），2026-12-05
- 语言：Kotlin，原生 Views（不是 Jetpack Compose）
- 界面语言：设置里可选 Español / 中文 / English，默认 Español
- 打包：`./build-apk.sh`（本机 Gradle 守护进程 TCP 被拦截，所以用 kotlinc + aapt2 + d8 + zipalign + apksigner 手动打包；工具链在 `tools/`，约 1 GB，不在源码 zip 里）
- APK：`app-debug.apk`（debug 签名，仅供直接安装，不能上架 Play Store）

## 功能（v1.2）

- 建比赛、加选手，轮数可设，不设按人数自动算
- 瑞士轮自动配对：同分优先、避免重复交手，奇数人数轮空
- BO3 记分：2-0 / 2-1 / 平局，胜 3 分、平 1 分、负 0 分；最新一轮显示在最上面
- 积分榜：积分 + OMW% + 小局胜率
- 淘汰赛：创建比赛时选不进 / 前 2 / 前 4 / 前 8 / 前 16 / 前 32（默认前 8），瑞士轮打完按此预选，可改；种子排位 1 打最后一名；BO3 必须分胜负；打完出冠军
- 选手库：加过的选手自动保存（roster.json），下次建比赛可勾选已保存选手，也可加新选手；设置里可管理选手库
- 本地保存：比赛/选手/轮次/比分存手机本地，关掉重开还在

## 源码结构

- `app/src/main/java/com/yugioh/swiss/MainActivity.kt` — 界面
- `app/src/main/java/com/yugioh/swiss/Swiss.kt` — 瑞士轮配对 + 积分榜
- `app/src/main/java/com/yugioh/swiss/Model.kt` — 数据模型（含淘汰赛、knockoutCut）
- `app/src/main/java/com/yugioh/swiss/Store.kt` — 本地保存
- `app/src/main/java/com/yugioh/swiss/Strings.kt` — 三语字符串
- `app/src/test/...` — 单元测试（SwissTest / KnockoutTest / KnockoutCutTest / StringsTest）

## 待办（用户已说以后要加）

- [ ] 背景：给 App 加背景图（主界面 / 比赛页），要游戏王风格
- [ ] UI 图标：应用图标、按钮图标、轮次/淘汰赛/积分榜图标
- [ ] （待用户发图或说风格后定）

## 版本记录

- v1.0（2026-12-05）：首版，瑞士轮 + BO3 + 积分榜 + 三语
- v1.1：轮次倒序、瑞士轮后淘汰赛（前 2/4/8）、选手库
- v1.2：创建比赛时选淘汰赛名额（前 2/4/8/16/32），淘汰赛通用到 32 强

## 备注

- 没有在真机/模拟器上跑过完整流程，首次实测以用户手机为准。
- 源码备份：`~/workspace/yugioh-swiss-project-v1.2.zip`（3.0 MB，不含 tools/，含 APK 和 debug.keystore）
- 项目 Space：游戏王瑞士轮比赛项目（Muse Space，版本记录 + 待办）
