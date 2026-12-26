# 知微（Zhiwei）v1.4.1 — 本机离线推理好感度显示器

基于 Kotlin + Jetpack Compose + Material 3（暖纸素雅风）构建的端侧离线好感度显示器，面向双人中文对话提供「微信原生转发聊天 ZIP / 合并转发文本 / 截图导入 → 气泡核对 → 9 档规则与 3 轴三角图好感度结果 → 手动加密归档与长期趋势图 → 脱敏 PNG / 动图 GIF 系统分享 → 可选自备 Key AI 回复草稿」完整闭环。

## 核心架构与隐私特性

- **包名**：`app.zhiwei.chatreview`（`versionCode=13` / `versionName=1.4.1`，`minSdk=26`，`targetSdk=35`，仅 `arm64-v8a`）
- **微信原生 ZIP 与文本转发系统分享接收（零新增权限）**：清单声明接收 `ACTION_SEND` / `ACTION_SEND_MULTIPLE` 的 `application/zip`、`application/octet-stream`、`text/*`（并保留既有 `image/*` 截图分享），仅读取 `content://` 授权流并在内存直接解包微信原生聊天记录 ZIP（兼容 GBK / UTF-8 文件名与正文，仅提取聊天记录 `.txt` 并忽略附件，内置条目数与解压大小上限防 zip bomb）；原生解析微信 `·昵称` / `年月日 时:分` / 正文及 `[图片] 文件名` 占位格式（同时兼容各类合并转发文本），映射到现有对话气泡结构，在核对页提供一键选择「哪位是我」，格式不标准时自动降级为可编辑原文 + 逐条确认说话人，后续离线打分流程完全不变
- **本机离线推理 · 默认零聊天上传**：好感度推理、OCR 与 SQLCipher 加密档案全部在手机本地运行，不申请系统通讯录权限（`READ_CONTACTS`），无 key 完整闭环完全不变；网络权限（`INTERNET` + `REQUEST_INSTALL_PACKAGES`）仅用于用户手动点击「检查更新」（经 `github.tbit.xin` 加速站下载安装）或用户主动开启并填入自备 LLM Key 后手动生成 AI 回复草稿，默认绝不后台自动联网
- **可选 AI 回复草稿（默认关闭 · 自备 Key）**：支持 OpenAI 兼容接口（DeepSeek / OpenAI / 通义千问 / Moonshot / 自定义 HTTPS 接口），精炼系统提示词结合好感度结论、风险门控与建议姿态生成可编辑、可一键复制的中文回复草稿；API Key 仅使用 Android Keystore AES-256-GCM 加密存本机，永不打印、不入仓、不入云备份
- **动图导出与脱敏分享（PNG + GIF）**：支持趋势图（静态 PNG 与曲线渐进动图 GIF）及单次好感度结果动图（3 轴三角图展开 + 分数推进 GIF）纯端侧离线编码导出，通过 `FileProvider` 拉起系统分享；趋势分享默认隐藏原备注名、默认相对天数、物理隔离原文与备忘
- **端侧模型（W4A32 + PP-OCRv6 tiny）**：统一复用 `ONNX Runtime 1.22.0` 运行好感度分析模型（W4A32 + 8K 词表）与 `PP-OCRv6 tiny` 中文离线 OCR（Apache-2.0，气泡区域锚定切分 + 头像列过滤 + 边框安全裁剪）；不另造加权总分，直接使用 v5 已门控好感度主分并在触发关门/暗讽门控时旁注原因
- **9 档确定性规则引擎**：纯本地模板产出结论与尊重边界的建议姿态，不含具体事件细节与操控话术，支持短对话自动降级与温差提醒
- **加密本机档案（SQLCipher AES-256 + Android Keystore）**：
  - 懒建库：默认不自动保存，结果页手动确认归档后才创建加密库
  - 默认 L1 仅存结构化指标（不含原文、永不存原图截图）；可选 L2 加密存储核对后文本
  - 支持 OCR 顶栏昵称预识别 + 三级匹配 + 一键确认、改名旧名自动保留为别名、群聊拦截；加密历史支持单条删除（时间线/档案详情/历史详情页）、按联系人删除（仅清空记录或连同档案一并删除，设置页与档案页双入口）及保留一键全清 + `VACUUM` 擦除空闲页
  - 应用内更新安装后通过系统 `MY_PACKAGE_REPLACED` 广播与安装器返回联动即时删除缓存安装包（无需等待下次冷启动）
  - `android:allowBackup="false"` 与 `data_extraction_rules.xml` 彻底排除云备份与 ADB 迁移
- **动态趋势图与脱敏分享**：Compose 原生 `Canvas` 绘制 3 层语义参考带、单调平滑推进线、可选表面温度虚线、空心短片段点、>14 天虚线断隔、App 内「▶ 播放历程」动画（遵守系统减弱动画设置）；静态 PNG 长图分享默认隐藏原备注名、默认相对天数、物理隔离原文与备忘

## 包结构

- `core/model`：领域不可变数据模型（说话人、气泡、推理输出、9 档形态、联系人与记录、脱敏分享模型）
- `core/dialogue`：对话文本/JSON 解析与合规内置样例
- `core/inference`：纯 Kotlin WordPiece 分词器、6 维结构特征提取、`OnnxInferenceEngine`
- `core/rules`：`ConclusionRuleEngine`（9 档互斥决策表 + 短对话降级 + 温差提醒）
- `core/ocr`：`PpOcrV6Engine`、`PpOcrV6PostProcessor`、`WechatBubbleRegionDetector`、`HeaderTitleParser`、`ContactMatcher`、`WechatBubbleSegmenter`、`WechatOcrPipeline`（PP-OCRv6 tiny ONNX、气泡锚定切分、EXIF 旋正、>4096 缩图、>8192 切片去重、双侧图片气泡、底色与灰区冲突拦截）
- `core/storage`：`KeystoreKeyManager`、`SqlCipherArchiveRepository`、`UserSettingsStore`
- `core/aidraft`：`AiDraftConfigStore`（Android Keystore AES-256-GCM 密钥保管）、`AiReplyPromptBuilder`（精炼系统提示词）、`AiReplyDraftClient`（OpenAI 兼容 HTTPS 客户端）
- `core/share`：`WechatZipArchiveExtractor`（内存有界安全解包微信原生聊天 ZIP，兼容 GBK/UTF-8 并防 zip bomb）、`ShareIntentExtractor`（系统分享 ZIP/文本/图片安全有界提取）、`WechatShareTextParser`（微信原生 `·昵称` TXT 与合并转发文本解析与降级回退）、`TrendShareModelBuilder`、`TrendSharePngRenderer`（1080×1280 脱敏 PNG）、`AnimatedGifEncoder`、`TrendShareGifRenderer`、`ResultShareGifRenderer`（纯 Kotlin GIF89a 动图导出）
- `feature/home`、`feature/review`、`feature/result`、`feature/contacts`、`feature/settings`：六页 Compose UI 与弹窗
- `ui/theme`、`ui/components`：暖纸素雅风 MD3 Design Tokens、3 轴三角图、交互趋势图与微线

## 本地资产与构建

为保持代码仓库轻量，`.gitignore` 已忽略 `*.onnx`、`*.apk`、`*.jpg`/`*.png`/`*.webp` 与各类签名密钥文件。端侧推理所需的 ONNX 模型权重随 [GitHub Releases](https://github.com/autumn231/zhiwei/releases) 一同发布，构建前从对应 Release 下载并放置到以下路径：

- `app/src/main/assets/favor-v5-w4a32.onnx`（对应 Release 附件 `favor-v5-w4a32.onnx`，W4A32 `accuracy_level=1` 好感度推理权重）
- `app/src/main/assets/ppocrv6/det.onnx`（对应 Release 附件 `ppocrv6-tiny-det.onnx`，官方 `PaddlePaddle/PP-OCRv6_tiny_det_onnx`，`1,780,590 B`，Apache-2.0）
- `app/src/main/assets/ppocrv6/rec.onnx`（对应 Release 附件 `ppocrv6-tiny-rec.onnx`，官方 `PaddlePaddle/PP-OCRv6_tiny_rec_onnx`，`4,462,639 B`，Apache-2.0）

仓库已包含 8K 词表 `app/src/main/assets/tokenizer.json`、`app/src/main/assets/model-config.json`、PP-OCRv6 官方 6,904 字符字典 `app/src/main/assets/ppocrv6/dict.txt` 及公开合成 464 题回归基准 `eval464_w4_fixture.json`。配置好 `local.properties`（或 `ANDROID_HOME`）后运行：

```sh
./gradlew testDebugUnitTest assembleRelease
```

`release` 构建默认开启 R8 混淆与资源压缩（`isMinifyEnabled = true`、`isShrinkResources = true`）。正式发布签名密钥仅在仓外保管并通过环境变量注入，不入仓：

- `ZHIWEI_KEYSTORE_PATH`：keystore（`.jks`/`.p12`）绝对路径
- `ZHIWEI_KEYSTORE_PASS_FILE` 或 `ZHIWEI_KEYSTORE_PASSWORD`：keystore 密码文件或密码
- `ZHIWEI_KEY_ALIAS`：签名密钥别名（默认 `zhiwei-release`）
- `ZHIWEI_KEY_PASS_FILE` 或 `ZHIWEI_KEY_PASSWORD`：密钥密码（可选，默认同 store 密码）

## 开源协议

本项目基于 [Apache License 2.0](LICENSE) 开源；内置的 PP-OCRv6 tiny 离线 OCR 模型同样遵循 Apache-2.0 协议。

## 边界声明

好感度结果仅反映当前对话片段的表现信号，不是对方真实好感或关系结论。
