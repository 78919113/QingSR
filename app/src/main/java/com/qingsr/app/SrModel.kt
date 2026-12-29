package com.qingsr.app

/**
 * 三种超分模式，分别对应 assets/models 里内置的三个 Real-ESRGAN 模型。
 * 三个模型都是原生 4×、RGB float32 0..1、NCHW 动态输入，推理流程完全一致，只是权重不同。
 * 2× 输出由引擎对 4× 结果做 2×2 区域平均下采样得到，保留重建细节又抗锯齿。
 */
enum class SrModel(
    val assetPath: String,
    val title: String,
    val shortLabel: String,
    val outputTag: String,
    val heavy: Boolean,
    val description: String,
) {
    GENERAL(
        assetPath = "models/real_esrgan_general_x4v3.onnx",
        title = "通用",
        shortLabel = "通用",
        outputTag = "通用超分",
        heavy = false,
        description = "轻量通用模型（约 5MB），速度最快，适合日常快速放大。",
    ),
    PHOTO(
        assetPath = "models/real_esrgan_x4plus.onnx",
        title = "照片",
        shortLabel = "照片",
        outputTag = "照片超分",
        heavy = true,
        description = "Real-ESRGAN x4plus 完整模型（约 67MB），照片纹理更细腻，但计算量大、速度较慢。",
    ),
    ANIME(
        assetPath = "models/realesrgan_x4plus_anime_6b.onnx",
        title = "动漫",
        shortLabel = "动漫",
        outputTag = "动漫超分",
        heavy = false,
        description = "Anime6B 二次元插画专用模型（约 18MB），线稿和色块边缘更干净，不重绘角色五官。",
    ),
}

/** 输出格式。PNG 无损但文件大；JPG 通用、体积小，可调质量。 */
enum class SrFormat(
    val label: String,
    val ext: String,
    val mime: String,
) {
    PNG("PNG", "png", "image/png"),
    JPG("JPG", "jpg", "image/jpeg"),
}
