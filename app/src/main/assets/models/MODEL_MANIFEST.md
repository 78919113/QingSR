# 模型清单（小晴超分 QingSR）

三个超分模型均为 Real-ESRGAN 官方权重转换的 ONNX（opset 17、动态 H/W、
输入 RGB float32 0..1 NCHW、原生 4× 输出）。2× 输出由 App 对 4× 结果做
2×2 区域平均下采样得到。

| 文件 | 模式 | 大小（字节） | SHA-256 |
| --- | --- | ---: | --- |
| `real_esrgan_general_x4v3.onnx` | 通用（轻量） | 4,866,428 | `a946f7a9397021b9b6b7e71df3d2821b04cc09ff244423b7ca79cb191ce4a00e` |
| `real_esrgan_x4plus.onnx` | 照片（完整） | 67,051,650 | `4851ec156207d271f5328605d0582eeb851e656227da8aca093ced9e60789291` |
| `realesrgan_x4plus_anime_6b.onnx` | 动漫 | 17,939,975 | `9a029dae374b2cd4c3eb2dbbed857e22e6d785687c767aa12828e7356b9fb378` |

合计 89,858,053 字节（约 85.7 MiB），所以 APK 较大属正常。

## 来源

- 上游权重：xinntao/Real-ESRGAN 官方发布
  - `realesr-general-x4v3.pth`（v0.2.5.0）
  - `RealESRGAN_x4plus.pth`（v0.1.0）
  - `RealESRGAN_x4plus_anime_6B.pth`（v0.2.2.4）
- ONNX 转换：Hugging Face `skillsafe-ai` 的三个仓库，`fetch_models.sh`
  里钉住了确切的 revision 与下载地址，并逐文件校验 SHA-256。
- 许可证：BSD 3-Clause，原文见同目录 `LICENSE_RealESRGAN.txt`，随 App 分发。

## 重新获取

```sh
./fetch_models.sh            # 默认写入 app/src/main/assets/models
```

已存在且哈希匹配的文件会跳过下载；哈希不匹配会报错并删除半成品。
