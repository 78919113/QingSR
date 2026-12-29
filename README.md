# 小晴超分 QingSR

独立的安卓图片超分 App：把模糊/低清图片在本机放大变清晰，全程离线，照片不上传。
名字「小晴超分 QingSR」与包名 `com.qingsr.app` 都是暂定的，想改随时改
（改名：`app/src/main/res/values/strings.xml` 的 `app_name`；
改包名：`app/build.gradle.kts` 的 `namespace`/`applicationId` + 源码目录与 package 声明一起改）。

- 版本：1.0.0（versionCode 1）
- 目标设备：OPPO Find X8（天玑 9400 / 12GB）等 arm64 安卓机，minSdk 29，targetSdk 36
- 技术：Kotlin + Jetpack Compose + ONNX Runtime，复用图片分割软件 Mochi v2.0.4
  已验证的分块推理引擎（256 块 / 32 边距 / XNNPACK 优先、失败退回 CPU）

## 功能（v1）

- 相册选图：单张 + 多选批量队列；也支持从相册/微信等「分享」图片进来
- 三种模式：**通用**（轻量，速度快）/ **照片**（Real-ESRGAN x4plus 完整模型，纹理细但慢）/
  **动漫**（Anime6B，线稿色块边缘干净）
- 倍率：2× / 4×。三个模型都是原生 4×，2× 是对 4× 结果做 2×2 区域平均下采样，
  保留重建细节又抗锯齿（不是简单拉伸）
- 分块推理防爆内存；单次输出上限最长边 12000、总量约 6400 万像素，超限会提前提示
- 处理进度（单张 % + 总进度 + 已用时间）与取消（块与块之间生效）
- 超分前后对比滑杆：左右拖动分隔线；双指缩放/平移看细节
- 结果保存到相册 `Pictures/小晴超分`，命名如 `原名_动漫超分4x.png`；
  可自动保存，也可手动保存单张/全部
- 分享结果（单张/多张，经 FileProvider）
- EXIF 方向处理（竖拍照片不会躺倒）；原图只读、绝不修改
- 输出格式 PNG（无损，流式编码不占大内存）/ JPG（质量 50–100 可调；
  JPG 需整图编码，输出超过 4000 万像素时请改用 PNG）
- 全程离线：清单里移除了 INTERNET 权限，模型内置本地推理
- 深浅色跟随系统，晴空蓝配色，单屏修图式布局（画布 + 底部参数面板）

## 模型

三个 Real-ESRGAN 模型内置在 `app/src/main/assets/models/`，合计约 90MB，
所以 APK 较大（约 110MB 量级）属正常。来源、哈希、许可证见
`app/src/main/assets/models/MODEL_MANIFEST.md` 与 `LICENSE_RealESRGAN.txt`。

源码包/仓库里不带 `.onnx` 文件（体积原因，`.gitignore` 已排除），
编译前先拉模型（已存在且哈希匹配会跳过）：

```sh
./fetch_models.sh
```

## 编译路线一：GitHub Actions（推荐，不用本地装环境）

工程已带 `.github/workflows/build.yml`：

1. 把工程推到你的 GitHub 仓库（main 分支）。
2. Actions 自动跑：装 JDK 17 + Android SDK → `fetch_models.sh` 拉模型并校验 →
   跑单元测试 → `assembleDebug`。
3. 在该次 run 的 **Artifacts** 里下载 `qingsr-debug-apk`，解压得到 `app-debug.apk`，
   传到手机安装即可。也可以在 Actions 页手动点 **Run workflow** 触发。

注意签名：CI 出的是 **debug 签名** APK。每次 CI 的 debug 密钥在 runner 上现生成，
不同次构建的签名可能不同，覆盖安装时若提示「签名不一致」，先卸载旧版再装新版
（相册里已保存的超分结果不受影响）。正式发布前应换成自己的 release 签名。

## 编译路线二：本地 Android Studio

1. 用 Android Studio 打开工程根目录（需 JDK 17、Android SDK 36）。
2. 先跑 `./fetch_models.sh` 确保模型在 `app/src/main/assets/models/`。
   （本地工作副本已带模型，可直接编译。）
3. 连接手机或选模拟器，Run；或命令行 `./gradlew assembleDebug`，
   APK 在 `app/build/outputs/apk/debug/app-debug.apk`。

## 工程结构

```
app/src/main/java/com/qingsr/app/
├── MainActivity.kt            入口 + 分享接收
├── SrViewModel.kt             队列/状态/批量调度/保存
├── SrModel.kt                 三种模式与输出格式定义
├── SuperResolutionEngine.kt   分块推理引擎 + 流式 PNG（复用自 Mochi）
├── OrtModelLoader.kt          模型落盘 + 会话缓存（复用自 Mochi）
├── ImageSupport.kt            EXIF/解码/存相册/分享
└── ui/
    ├── SrScreen.kt            单屏修图式 UI（对比滑杆/缩放/队列/参数面板）
    └── Theme.kt               晴空蓝深浅色主题
```

## 已知限制（v1）

- 处理在前台进行，切到后台太久可能被系统回收；大批量建议保持 App 在前台。
- 照片模式（x4plus）计算量大，大图 4× 可能需要数分钟；通用模式快很多。
- HEIF/AVIF 等 BitmapFactory 不支持的格式走 ImageDecoder 兜底整图解码，
  超大图内存占用更高；尺寸以解码实际值为准校验，不静默改尺寸。
- 透明 PNG 超分后按不透明处理（模型是 RGB 三通道），alpha 不保留。
