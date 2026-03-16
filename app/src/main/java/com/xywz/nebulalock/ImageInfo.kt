package com.xywz.nebulalock

/**
 * 代表一个加密图片的信息
 * @param uuid 随机生成的唯一文件名（不带后缀）
 * @param iv 加密时使用的初始化向量
 * @param description 可选描述
 */
data class ImageInfo(
    val uuid: String,
    val iv: ByteArray,
    val description: String = ""
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as ImageInfo
        if (uuid != other.uuid) return false
        if (!iv.contentEquals(other.iv)) return false
        return true
    }

    override fun hashCode(): Int {
        var result = uuid.hashCode()
        result = 31 * result + iv.contentHashCode()
        return result
    }
}