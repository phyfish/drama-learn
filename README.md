# DramaLearn · 美剧学堂
<img width="1280" height="640" alt="repository-open-graph" src="https://github.com/user-attachments/assets/4f5f3d2e-62cf-4e61-b940-d71cba2ab5ff" />

DramaLearn（美剧学堂）是基于 [FongMi TV](https://github.com/FongMi/TV) / CatVod 生态二次开发的 Android 手机端影音应用（mobile flavor）。保留原有点播、直播、EPG/回看、Spider（JavaScript / Python）、解析、投屏、本地 HTTP 服务、字幕与弹幕等能力，内置面向美剧学习的字幕学习工具，并围绕 **WebHome 自定义首页** 提供一整套增强能力。

项目的核心目标不是替换 CSP / Spider 体系，而是让 CSP 站点首页成为一个真正可开发的网页应用：用 HTML / CSS / JavaScript 定制首页，再通过 App 暴露的 Native 能力完成搜索、播放、跨域请求、资源代理、最近观看、网盘检测与状态同步。

## 功能特性

### 美剧学习

- **美剧学习分屏**：竖屏点击「美剧学习」进入上视频、下字幕列表的分屏模式，字幕随播放自动滚动并高亮当前句，点句即跳转；横屏可打开右侧字幕栏（视频与字幕栏比例可拖动），退出分屏、切横屏全屏或画中画时自动恢复布局。
- **点词查词词卡**：字幕中的英文单词可直接点击，词卡展示音标、词性、释义、词形还原（原形 / 推测）、同义词与发音，支持收藏至生词本、加入单词集、标记学习状态（不会 / 模糊 / 认识）。内置精简 ECDICT 离线词库，未收录词条联网后补全。
- **生词本**：搜索、按学习状态筛选、按字母 / 收藏时间 / 词性排序；支持自定义单词集、导入个人 / 开源词表（纯文本，以及 KyleBing english-vocabulary 风格的 TSV / JSON / JSONL）与分组、同义词缓存，可导出 TXT / CSV / Anki TSV。
- **动态字幕**：按单词学习状态实时改变字幕样式（红下划线＝不会、黄下划线＝模糊、变淡＝认识、蓝色点线＝词表词），可在生词本或字幕设置中开关并查看统计。
- **AB 复读与片段单词**：字幕行可设 A / B 点循环复读；「AB 片段单词」按片段出现顺序取词，按考纲级别分组推荐、每批最多 10 词，直接进入单词训练。
- **单词训练**：卡片式流程，先回想再对答案，标记 不会 / 模糊 / 认识，支持撤销、分组推进、只练未掌握与进度统计，状态即时同步到动态字幕。
- **字幕语言与遮挡**：双语 / 仅中文 / 仅英文切换；遮挡板可拖动、缩放、重置并保存位置，用来遮住画面硬字幕。
- **字幕内容浏览**：字幕列表支持关键词筛选、跟随当前播放或自由浏览、点击跳转与加载失败重试。

### WebHome 与扩展

- **WebHome 自定义首页 / App Native SDK**：首页由网页实现，通过原生桥接完成搜索、播放、代理、存储与状态同步。
- **WebHome 扩展**：给真实网页注入用户脚本，支持本地文件、远程 manifest、直接代码、表单生成或 JSON；可按当前点播配置的站点多选匹配，也支持 CSP key 正则；自带调试工作台（Web 预览、Console、Network、Elements、代码保存预览）。
- **站点注入**：添加自定义 WebHome 或通用 CSP 站点，独立表单维护启用状态、插入位置、首页、搜索和换源行为；支持粘贴松散站点 JSON 自动识别归类。
- **管理页面 / 局域网 HTTP**：App 内启动局域网管理页 `/m`，可管理本机或远端设备文件、登录态、同步目录、站点注入、接口、壳代理、搜索和推送，前台服务保活。
- **一键同步**：同一局域网内多设备同步配置、站源数据、登录态、WebHome 数据、搜索记录、观看历史、收藏和应用设置，逐项可选。

### 播放与数据增强

- **网盘检测**：内置网盘分享链接有效性检测，WebHome 与本地 HTTP API 均可调用。
- **站点健康排序**：自动学习站点搜索、详情和播放成功率，搜索与换源优先使用更可用的站点；默认仍保留用户配置顺序，可在弹窗内单独开启。
- **观影记录同步**：独立总览页管理总开关、本机 API 修改开关、远端同步源与 Webhook 上报；支持 `/api/playback/current` 读取，以及批量写入 / 删除接口，附带 Cloudflare、Deno、Vercel、Go、Rust 五种中转服务端实现。
- **远程托管**：通过自建中转服务绑定多台设备，支持设备状态、远程搜索 / 推送、接口配置、主页设置、一键同步和最近日志；Go / Rust 版支持 WebSocket 实时通道，不可用时自动回退 HTTP 轮询，详见 [`serverless/`](serverless/)。
- **登录态学习**：手动开启后学习 Cookie、Token、接口 Jar 网盘登录文件等登录态路径，待确认项可在管理页查看 / 编辑并参与同步。
- **APP 代理**：配置代理地址和域名匹配规则，可按当前站点自动建议代理域名。
- **调试日志**：本机与局域网日志查看入口；崩溃界面提供可复制的局域网日志地址，未开启调试日志时自动保留临时崩溃会话。

### 播放内核

- **ExoPlayer（Media3）**：定制 `androidx.media3` 本地 Maven 产物与 `nextlib-media3ext` FFmpeg renderer，支持 AV3A 软解、Dolby Vision 转换链、实时 WebSocket 弹幕等。
- **MPV**：配合 `libplayer.so` JNI 桥接与独立打包的 `libmpv.so` / FFmpeg / libplacebo，支持 Vulkan / OpenGL、HDR、Dolby Vision、OSD 与光盘 / 网络播放。
- **IJK**：保留 TVBoxOSC FFmpeg 4.0 ABI 的两套 ARM 预编译库，供兼容链路使用。

## 未来计划

以下为规划中的美剧学习增强功能，**当前版本尚未实现**，仅作路线图记录；按「字幕获取 → 学习产出 → 体验打磨」推进，具体形态以实际发布为准。

### 字幕获取与整理

- **字幕自动导入**：通过 SAF 选择整个字幕文件夹递归索引，按文件名季集（如 `S01E02` / `1x03` / `第12集`）或选集顺序自动配对；源播放时可按剧集清单批量预配在线字幕，切集自动挂载，且不覆盖源站自带字幕。
- **网盘字幕自动挂载**：网盘 / 云盘直链播放时，依次尝试「内嵌英文原版轨 → 外挂字幕 → 本地索引 → 在线匹配」，减少手动选轨；自定义网盘域名可后续扩充识别表。
- **仅美剧展示开关**：提供展示层过滤，只显示美剧相关条目，不修改、不删除用户的片源配置、观看历史或收藏。

### 学习产出与互动

- **台词本导出**：根据已下载或在线获取的字幕生成台词本（PDF / Word），一句一行、排版不拥挤；支持字号、字体颜色与背景等界面风格定制，以及批量导出。
- **字幕句子跟读评测**：字幕行右侧麦克风入口，录音（≤8 秒）可回放对照，使用系统离线语音识别做词级对齐并给出可解释的准确率 / 完整度 / 流利度评分；无识别引擎时明确标「未评分」，不编造分数，达标联动生词本掌握状态。
- **字幕精准搜索**：英文单词默认整词精确命中，支持 `go*` 显式前缀与 `"look at"` 字面短语，解决搜 `go` 命中 `god` 的问题。
- **词根词缀排序**：新增独立排序维度，统一覆盖字幕点词词卡、导入词表与生词本 / 词集三入口；离线拆分「前缀 + 词根 + 后缀」并显示词根含义，未命中词不丢失。
- **角色 / 说话者标注**：探索结合公开角色标注数据源与字幕内容做说话者匹配，为台词本与字幕列表增加角色名；无标注信息的字幕保持原样。

### 界面与流畅度

- **横屏极简控制栏**：横屏全屏时压缩为不超过 32dp 的细条，其余动作收进「⋯」横向抽屉，可一键切回经典栏；竖屏、锁屏、画中画保持原样。
- **横屏 AB 掌握闭环**：AB 状态条显示「未掌握 X / 共 Y」与「只练未掌握」快捷入口，设好 A / B 后提示片段词数，训练后回到播放页继续 AB 循环并同步动态字幕。
- **收藏方式与生词本流畅度**：收藏按钮右侧扩展「收藏 / 加入上次词集 / 加入新词集」三选，不改变原单击行为与卡片尺寸；生词本采用后台合并落盘、DiffUtil 局部刷新与搜索防抖，改善大词表下的卡顿。

# 赞助支持

本项目完全免费开源，如果对你学习美剧有帮助，可以赞助支持，任何赞助所得将会用于本项目的完善与更新
<p align="center"><img width="220" src="https://github.com/user-attachments/assets/粘贴支付宝新地址" alt="支付宝" />&emsp;&emsp;<img width="220" src="https://github.com/user-attachments/assets/970a67e2-2d0a-4784-a402-4a015a8f7ca8" alt="微信支付" /></p>



## 文档

| 文档                                              | 内容                                                                   |
| ----------------------------------------------- | -------------------------------------------------------------------- |
| [开发者接入文档](docs/integration/README.md)           | 总配置、点播源、Spider、Result/Vod、直播/EPG/回看、解析器、字幕、弹幕、播放结果、本地代理、扩展包          |
| [应用完整开发文档](webhome-devkit/docs/应用完整开发文档.md)     | 配置字段、Spider 开发、本地 HTTP 端点、WebHome SDK、扩展脚本、管理页、远程托管、观影记录同步、隐藏功能与最佳实践 |
| [WebHome 开发套件](webhome-devkit/README.md)        | 主页 / 扩展示例、模板、调试工具与 AI Skills                                         |
| [远程托管服务](serverless/)                           | Cloudflare / Deno / Vercel / Go / Rust 五种中转服务端部署与二进制                 |
| [构建与 native 依赖重建](docs/BUILD.md)                | 环境要求、常用打包命令、MPV / IJK / Media3 重建、签名与常见构建失败排查                        |
| [主题兼容矩阵](docs/webtheme-compatibility-matrix.md) | Android 运行时能力注册表生成的页面契约、权限与 Bridge 兼容矩阵                              |

## 快速开始

### 环境要求

- **JDK 21**（`sourceCompatibility` / `targetCompatibility` 均为 21）
- **Python 3.10**（Chaquo 构建与运行时固定版本）
- **Android SDK Platform 37**、**Build Tools 37.0.0**（`compileSdk=37`、`minSdk=24`、`targetSdk=28`）
- 使用仓库内置 Gradle Wrapper：Gradle 9.5.1 + Android Gradle Plugin 9.2.1
- 能访问 Maven Central、Google Maven、Gradle Plugin Portal 与 JitPack

NDK（`29.0.14206865` 用于 MPV / JNI，`28.2.13676358` 用于 IJK）仅在重建 native 依赖时需要；普通打包直接使用仓库内已提交的预编译二进制。

### 克隆与打包

```bash
git clone <你的仓库地址> drama-learn
cd drama-learn
printf 'sdk.dir=%s\n' "$ANDROID_HOME" > local.properties
bash gradlew :app:assembleMobileArm64_v8aDebug
```

支持 `arm64-v8a` 与 `armeabi-v7a` 两个 ABI，debug / release 常用组合：

```bash
# debug（本地测试，构建更快）
bash gradlew :app:assembleMobileArm64_v8aDebug
bash gradlew :app:assembleMobileArmeabi_v7aDebug

# release（分发或正式发布）
bash gradlew :app:assembleMobileArm64_v8aRelease
bash gradlew :app:assembleMobileArmeabi_v7aRelease
```

APK 输出在 `app/build/outputs/apk/<flavor>/<variant>/`，例如：

```text
app/build/outputs/apk/mobileArm64_v8a/debug/app-mobile-arm64-v8a-debug.apk
```

安装到设备：

```bash
adb install -r app/build/outputs/apk/mobileArm64_v8a/debug/app-mobile-arm64_v8a-debug.apk
```

未配置签名时 release 包使用 debug signing 兜底；正式签名在根目录 `local.properties` 中配置 `storeFile` / `keyAlias` / `storePassword` / `keyPassword`。更多细节（快速 Release、MPV / IJK / Media3 重建、常见构建错误）见 [docs/BUILD.md](docs/BUILD.md)。

### 质量校验

仓库内置 `.github/workflows/ci-checks.yml`，提交前可在本地运行同样的检查：

```bash
python3 scripts/check_repo_invariants.py
python3 -m unittest discover -s scripts/tests -p 'test_agent_verification.py'
```

## 目录结构

```text
app/             Android 手机端应用（mobile flavor）
catvod/          CatVod 抽象层、Spider 接口、网络与代理工具
quickjs/         JavaScript Spider 运行时
chaquo/          Python Spider 运行时
nodejs/          Node.js 运行支持
webhome-devkit/  WebHome 开发套件（文档、主页 / 扩展示例、模板、AI skills）
docs/            开发者接入文档、主题兼容矩阵与构建手册
scripts/         依赖构建脚本、仓库不变量校验与测试
third_party/     Media3 本地 Maven、nextlib 源码、MPV JNI 源码、补丁与版本锁定文件
serverless/      远程托管中转服务器（Cloudflare / Deno / Vercel / Go / Rust）
other/           项目 Logo 图片
```

## 上游基线

| 仓库                                                     | 分支                   | Commit                                                    |
| ------------------------------------------------------ | -------------------- | --------------------------------------------------------- |
| [TV](https://github.com/FongMi/TV)                     | `fongmi`             | `1a19fee278fa2234da725d61a53bf59b69fe9127`（`560 / 5.6.0`） |
| [FFmpeg](https://github.com/FongMi/FFmpeg)             | `release-9.0-fongmi` | `177f090e0503b7e013922ca903bde14b1c375f18`                |
| [mpv-android](https://github.com/FongMi/mpv-android)   | `fongmi`             | `99a60ad2141d5ace94453590903c2c6b9a0a2443`                |
| [media](https://github.com/FongMi/media)               | `release`            | `2bc207851df311340767e913931ca7b28cab1794`                |
| [mpv](https://github.com/FongMi/mpv)                   | `fongmi`             | `cca559b41ceb0bb7731cf6ef2e1f33276cd30c42`                |
| [libplacebo](https://github.com/FongMi/libplacebo)     | `fongmi`             | `b694a21bf2dc176c1e98b8a13c6421a0de5f3da5`                |
| [CatVodSpider](https://github.com/FongMi/CatVodSpider) | `main`               | `a511a606a287089dffdd8374db75d95ec5f372b6`                |

机器可读记录见 [`third_party/fongmi-repositories-lock.json`](third_party/fongmi-repositories-lock.json)。










# 免责声明

DramaLearn 是基于开源生态二次开发的技术学习与研究项目，软件本体完全免费，不提供任何付费服务、影视内容、直播源、接口源、资源存储或内容分发能力。

本软件仅供技术学习、研究和个人测试使用，请在下载、安装或试用后 24 小时内自行卸载。继续使用本软件所产生的一切行为及后果，由使用者自行承担。

本软件不内置、不售卖、不传播任何影视资源，不对用户自行添加的接口、站源、插件、脚本、链接、网盘资源或第三方服务内容负责。使用者应遵守所在地法律法规，尊重版权方和内容提供方的合法权益，不得将本软件用于任何侵权、盗版、传播非法内容或其他违法违规用途。

严禁任何个人或组织以本软件名义进行售卖、引流、收费维护、会员服务、广告变现、盒子预装、电视盒子捆绑销售或其他任何形式的获益行为。对于将本软件内置于电视盒子、机顶盒、付费套餐或商业服务中进行销售、推广的行为，项目方明确反对并予以谴责。

## 致谢与许可

- 感谢 [FongMi](https://github.com/FongMi) 及 CatVod 生态提供的开源基础、播放内核与 Spider 运行时。
- **开源词典**：离线词库来自 [ECDICT](https://github.com/skywind3000/ECDICT)（MIT License，Copyright © 2025 Linwei）。应用内置其精简词库 [`ecdict_core.tsv`](app/src/main/assets/study/ecdict_core.tsv)（约 2.7 万词条，含音标、词性、释义及考纲 / 词频元数据），由 [`scripts/build_ecdict_core.py`](scripts/build_ecdict_core.py) 生成，完整许可随包附于 [`ECDICT-LICENSE.txt`](app/src/main/assets/study/ECDICT-LICENSE.txt)。
- **开源单词表**：词表导入兼容 [KyleBing/english-vocabulary](https://github.com/KyleBing/english-vocabulary)（初中 / 高中 / 四级 / 六级 / 考研 / 托福 / SAT，TXT / TSV / JSON / JSONL）及通用纯文本词表，可按需导入为自定义单词集或分组。
- **在线查词补全**（可选，离线时自动跳过）：使用开源 [Free Dictionary API](https://dictionaryapi.dev)（基于 Wiktionary）补全音标、释义与发音，并用 MyMemory 翻译做中文释义兜底。
- 本项目以 [GPL-3.0](LICENSE.md) 许可证开源。使用、修改或再分发时请遵守许可证条款，并保留上游版权与许可声明。
