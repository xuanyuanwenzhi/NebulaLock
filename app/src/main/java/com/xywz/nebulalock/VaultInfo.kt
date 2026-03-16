package com.xywz.nebulalock

/**
 * 代表一个密码本的信息，用于在首页展示和传递
 */
data class VaultInfo(
    val filePath: String,          // 文件绝对路径
    val displayName: String,       // 显示名称（来自 JSON 的 name 字段）
    val hasAlgorithm: Boolean,     // 文件中是否包含算法信息（用于自动填充）
    val hasIterations: Boolean,    // 文件中是否包含迭代次数
    val algorithm: String? = null, // 算法字符串（如果存在）
    val iterations: Int? = null,   // 迭代次数（如果存在）
    val lastModified: Long = 0L,   // 文件最后修改时间（用于排序）
    val securityQuestion: String? = null // 密保问题（如果存在）
)