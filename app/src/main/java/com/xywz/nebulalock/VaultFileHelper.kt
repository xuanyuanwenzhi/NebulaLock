package com.xywz.nebulalock

import android.content.Context
import android.os.Build
import android.os.Environment
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.SecureRandom
import java.util.UUID

// 导入项目中已存在的类
import com.xywz.nebulalock.ImageInfo
import com.xywz.nebulalock.KdfAlgorithm
import com.xywz.nebulalock.VaultInfo
import com.xywz.nebulalock.CryptoHelper

/**
 * 通用文件附件信息
 */
data class FileInfo(
    val uuid: String,                // 随机文件名（无扩展名）
    val iv: ByteArray,               // 加密 IV
    val originalName: String,        // 原始文件名（含扩展名）
    val size: Long,                  // 文件大小（字节）
    val mimeType: String? = null     // MIME 类型（可选，用于分享）
)

/**
 * 保险箱文件管理核心类（整合版）
 * 功能：
 * 1. 兼容旧版图片管理
 * 2. 新增通用文件加密存储/读取/删除
 * 3. 安全的元数据加密存储（避免明文暴露文件信息）
 * 4. 完整的保险箱创建/解析/更新/重置/删除功能
 */
object VaultFileHelper {

    private const val FOLDER_NAME = "NebulaLock"
    private const val IMAGES_SUBFOLDER = "images"
    private const val FILES_SUBFOLDER = "files"

    // ===================== 基础目录管理 =====================
    // 获取根目录（优化：移除冗余的版本判断逻辑）
    fun getRootFolder(): File? {
        val root = Environment.getExternalStorageDirectory()
        val folder = File(root, FOLDER_NAME)
        return if (folder.exists() || folder.mkdirs()) folder else null
    }

    // 获取图片存储目录
    fun getImagesFolder(): File? {
        val root = getRootFolder() ?: return null
        val imagesFolder = File(root, IMAGES_SUBFOLDER)
        if (!imagesFolder.exists()) imagesFolder.mkdirs()
        return imagesFolder
    }

    // 获取文件存储目录
    fun getFilesFolder(): File? {
        val root = getRootFolder() ?: return null
        val filesFolder = File(root, FILES_SUBFOLDER)
        if (!filesFolder.exists()) filesFolder.mkdirs()
        return filesFolder
    }

    // ===================== 保险箱核心操作 =====================
    // 创建新保险箱（含加密元数据初始化）
    fun createVault(
        context: Context,
        displayName: String,
        fileName: String,
        masterKeySeed: ByteArray,
        password: String,
        securityQuestion: String?,
        securityAnswer: String?,
        kdf: KdfAlgorithm,
        iterations: Int,
        hideAlgorithm: Boolean,
        hideIterations: Boolean
    ): String? {
        val folder = getRootFolder() ?: return null
        val safeFileName = if (fileName.endsWith(".nl")) fileName else "$fileName.nl"
        val file = File(folder, safeFileName)

        // 生成加密相关参数
        val passwordSalt = CryptoHelper.generateSalt()
        val questionSalt = CryptoHelper.generateSalt()
        val masterKeyIv = CryptoHelper.generateIv()
        val masterKeyIvByQuestion = CryptoHelper.generateIv()
        val contentIv = CryptoHelper.generateIv()

        // 派生密码/密保密钥
        val secondaryKeyPassword = when (kdf) {
            KdfAlgorithm.PBKDF2_SHA256 -> CryptoHelper.deriveKeyPbkdf2(password, passwordSalt, iterations, "PBKDF2WithHmacSHA256")
            KdfAlgorithm.PBKDF2_SHA512 -> CryptoHelper.deriveKeyPbkdf2(password, passwordSalt, iterations, "PBKDF2WithHmacSHA512")
        }
        val secondaryKeyQuestion = if (!securityQuestion.isNullOrBlank() && !securityAnswer.isNullOrBlank()) {
            when (kdf) {
                KdfAlgorithm.PBKDF2_SHA256 -> CryptoHelper.deriveKeyPbkdf2(securityAnswer, questionSalt, iterations, "PBKDF2WithHmacSHA256")
                KdfAlgorithm.PBKDF2_SHA512 -> CryptoHelper.deriveKeyPbkdf2(securityAnswer, questionSalt, iterations, "PBKDF2WithHmacSHA512")
            }
        } else null

        // 加密主密钥
        val encryptedMasterKey = CryptoHelper.encryptAesGcm(masterKeySeed, secondaryKeyPassword, masterKeyIv)
        val encryptedMasterKeyByQuestion = secondaryKeyQuestion?.let {
            CryptoHelper.encryptAesGcm(masterKeySeed, it, masterKeyIvByQuestion)
        }

        // 构建保险箱JSON（加密元数据，移除明文字段）
        val json = JSONObject().apply {
            put("version", 1)
            put("name", displayName)
            put("masterKeyAlgo", "AES-256-GCM")
            // 可选字段：算法/迭代次数
            if (!hideAlgorithm) {
                put("secondaryKeyAlgo", when (kdf) {
                    KdfAlgorithm.PBKDF2_SHA256 -> "PBKDF2-HMAC-SHA256"
                    KdfAlgorithm.PBKDF2_SHA512 -> "PBKDF2-HMAC-SHA512"
                })
            }
            if (!hideIterations) put("pbkdf2Iterations", iterations)
            // 密码相关
            put("passwordSalt", CryptoHelper.toBase64(passwordSalt))
            put("masterKeyIv", CryptoHelper.toBase64(masterKeyIv))
            put("encryptedMasterKey", CryptoHelper.toBase64(encryptedMasterKey))
            // 密保相关（可选）
            if (secondaryKeyQuestion != null) {
                put("securityQuestion", securityQuestion)
                put("questionSalt", CryptoHelper.toBase64(questionSalt))
                put("masterKeyIvByQuestion", CryptoHelper.toBase64(masterKeyIvByQuestion))
                put("encryptedMasterKeyByQuestion", CryptoHelper.toBase64(encryptedMasterKeyByQuestion!!))
            }
            // 内容加密参数
            put("encryptedContentIv", CryptoHelper.toBase64(contentIv))
            put("encryptedContent", "")
            // 加密元数据（图片/文件列表）
            put("encryptedImages", CryptoHelper.toBase64(encryptMetadata("[]", masterKeySeed)))
            put("encryptedFiles", CryptoHelper.toBase64(encryptMetadata("[]", masterKeySeed)))
        }

        return try {
            FileOutputStream(file).use { out ->
                out.write(json.toString(2).toByteArray())
            }
            file.absolutePath
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    // 解析保险箱文件（仅解析基本信息，不包含加密元数据）
    fun parseVaultFile(file: File): VaultInfo? {
        return try {
            val content = file.readText()
            val json = JSONObject(content)
            val name = json.optString("name").takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
            VaultInfo(
                filePath = file.absolutePath,
                displayName = name,
                hasAlgorithm = json.has("secondaryKeyAlgo"),
                hasIterations = json.has("pbkdf2Iterations"),
                algorithm = if (json.has("secondaryKeyAlgo")) json.getString("secondaryKeyAlgo") else null,
                iterations = if (json.has("pbkdf2Iterations")) json.getInt("pbkdf2Iterations") else null,
                lastModified = file.lastModified(),
                securityQuestion = json.optString("securityQuestion").takeIf { it.isNotBlank() }
            )
        } catch (e: JSONException) {
            e.printStackTrace()
            null
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    // 扫描所有保险箱
    fun scanVaults(): List<VaultInfo> {
        val folder = getRootFolder() ?: return emptyList()
        return folder.listFiles { file -> file.extension == "nl" }
            ?.mapNotNull { parseVaultFile(it) }
            ?.sortedBy { it.displayName } ?: emptyList()
    }

    // ===================== 元数据加密/解密 =====================
    // 加密元数据（JSON字符串 → IV+密文字节数组）
    private fun encryptMetadata(jsonStr: String, key: ByteArray): ByteArray {
        val iv = CryptoHelper.generateIv()
        val encrypted = CryptoHelper.encryptAesGcm(jsonStr.toByteArray(), key, iv)
        return iv + encrypted
    }

    // 解密元数据（IV+密文字节数组 → JSON字符串）
    private fun decryptMetadata(encryptedData: ByteArray, key: ByteArray): String? {
        return try {
            val iv = encryptedData.sliceArray(0..11)
            val ciphertext = encryptedData.sliceArray(12 until encryptedData.size)
            val decrypted = CryptoHelper.decryptAesGcm(ciphertext, key, iv)
            String(decrypted)
        } catch (e: Exception) {
            null
        }
    }

    // ===================== 内容更新（文本+图片+文件） =====================
    // 全量更新：文本+图片+文件附件（加密元数据存储）
    fun updateVaultContentWithAttachments(
        filePath: String,
        newEncryptedContent: ByteArray,
        newIv: ByteArray,
        images: List<ImageInfo>,
        files: List<FileInfo>,
        masterKey: ByteArray
    ): Boolean {
        val file = File(filePath)
        if (!file.exists()) return false

        return try {
            val json = JSONObject(file.readText())
            // 更新文本内容
            json.put("encryptedContent", CryptoHelper.toBase64(newEncryptedContent))
            json.put("encryptedContentIv", CryptoHelper.toBase64(newIv))

            // 构建并加密图片元数据
            val imagesArray = JSONArray()
            images.forEach { img ->
                imagesArray.put(JSONObject().apply {
                    put("uuid", img.uuid)
                    put("iv", CryptoHelper.toBase64(img.iv))
                    put("description", img.description)
                })
            }
            json.put("encryptedImages", CryptoHelper.toBase64(encryptMetadata(imagesArray.toString(), masterKey)))

            // 构建并加密文件元数据
            val filesArray = JSONArray()
            files.forEach { fileInfo ->
                filesArray.put(JSONObject().apply {
                    put("uuid", fileInfo.uuid)
                    put("iv", CryptoHelper.toBase64(fileInfo.iv))
                    put("originalName", fileInfo.originalName)
                    put("size", fileInfo.size)
                    fileInfo.mimeType?.let { put("mimeType", it) }
                })
            }
            json.put("encryptedFiles", CryptoHelper.toBase64(encryptMetadata(filesArray.toString(), masterKey)))

            // 移除旧明文字段（安全优化）
            json.remove("images")
            json.remove("files")

            file.writeText(json.toString(2))
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    // 兼容旧版：仅更新文本+图片
    fun updateVaultContent(
        filePath: String,
        newEncryptedContent: ByteArray,
        newIv: ByteArray,
        images: List<ImageInfo>,
        masterKey: ByteArray
    ): Boolean {
        return updateVaultContentWithAttachments(filePath, newEncryptedContent, newIv, images, emptyList(), masterKey)
    }

    // ===================== 图片操作（兼容旧版） =====================
    // 保存图片（加密存储）
    fun saveImage(masterKey: ByteArray, imageBytes: ByteArray): ImageInfo? {
        val imagesFolder = getImagesFolder() ?: return null
        val uuid = UUID.randomUUID().toString()
        val iv = CryptoHelper.generateIv()
        val encrypted = CryptoHelper.encryptAesGcm(imageBytes, masterKey, iv)
        val imageFile = File(imagesFolder, uuid)
        return try {
            FileOutputStream(imageFile).use { out ->
                out.write(encrypted)
            }
            ImageInfo(uuid, iv, "")
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    // 加载并解密图片
    fun loadImage(masterKey: ByteArray, uuid: String, iv: ByteArray): ByteArray? {
        val imagesFolder = getImagesFolder() ?: return null
        val imageFile = File(imagesFolder, uuid)
        if (!imageFile.exists()) return null
        return try {
            val encrypted = imageFile.readBytes()
            CryptoHelper.decryptAesGcm(encrypted, masterKey, iv)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    // 删除图片文件
    fun deleteImage(uuid: String): Boolean {
        val imagesFolder = getImagesFolder() ?: return false
        val imageFile = File(imagesFolder, uuid)
        return imageFile.exists() && imageFile.delete()
    }

    // ===================== 通用文件操作（新增） =====================
    // 保存通用文件（加密存储）
    fun saveFile(masterKey: ByteArray, fileBytes: ByteArray, originalName: String, mimeType: String? = null): FileInfo? {
        val filesFolder = getFilesFolder() ?: return null
        val uuid = UUID.randomUUID().toString()
        val iv = CryptoHelper.generateIv()
        val encrypted = CryptoHelper.encryptAesGcm(fileBytes, masterKey, iv)
        val file = File(filesFolder, uuid)
        return try {
            FileOutputStream(file).use { out ->
                out.write(encrypted)
            }
            FileInfo(uuid, iv, originalName, fileBytes.size.toLong(), mimeType)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    // 加载并解密文件
    fun loadFile(masterKey: ByteArray, uuid: String, iv: ByteArray): ByteArray? {
        val filesFolder = getFilesFolder() ?: return null
        val file = File(filesFolder, uuid)
        if (!file.exists()) return null
        return try {
            val encrypted = file.readBytes()
            CryptoHelper.decryptAesGcm(encrypted, masterKey, iv)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    // 删除文件
    fun deleteFile(uuid: String): Boolean {
        val filesFolder = getFilesFolder() ?: return false
        val file = File(filesFolder, uuid)
        return file.exists() && file.delete()
    }

    // ===================== 凭证管理 =====================
    // 更新保险箱凭证（密码/密保）
    fun updateVaultCredentials(
        filePath: String,
        masterKey: ByteArray,
        newPassword: String?,
        newSecurityQuestion: String?,
        newSecurityAnswer: String?,
        kdf: KdfAlgorithm,
        iterations: Int,
        hideAlgorithm: Boolean,
        hideIterations: Boolean
    ): Boolean {
        val file = File(filePath)
        if (!file.exists()) return false

        return try {
            val json = JSONObject(file.readText())
            val displayName = json.getString("name")

            val passwordSalt = CryptoHelper.generateSalt()
            val questionSalt = CryptoHelper.generateSalt()
            val masterKeyIv = CryptoHelper.generateIv()
            val masterKeyIvByQuestion = CryptoHelper.generateIv()

            // 加密主密钥（密码更新）
            val encryptedMasterKey = if (!newPassword.isNullOrBlank()) {
                val secondaryKeyPassword = when (kdf) {
                    KdfAlgorithm.PBKDF2_SHA256 -> CryptoHelper.deriveKeyPbkdf2(newPassword, passwordSalt, iterations, "PBKDF2WithHmacSHA256")
                    KdfAlgorithm.PBKDF2_SHA512 -> CryptoHelper.deriveKeyPbkdf2(newPassword, passwordSalt, iterations, "PBKDF2WithHmacSHA512")
                }
                CryptoHelper.encryptAesGcm(masterKey, secondaryKeyPassword, masterKeyIv)
            } else {
                CryptoHelper.fromBase64(json.getString("encryptedMasterKey"))
            }

            // 加密主密钥（密保更新）
            val encryptedMasterKeyByQuestion = if (!newSecurityQuestion.isNullOrBlank() && !newSecurityAnswer.isNullOrBlank()) {
                val secondaryKeyQuestion = when (kdf) {
                    KdfAlgorithm.PBKDF2_SHA256 -> CryptoHelper.deriveKeyPbkdf2(newSecurityAnswer, questionSalt, iterations, "PBKDF2WithHmacSHA256")
                    KdfAlgorithm.PBKDF2_SHA512 -> CryptoHelper.deriveKeyPbkdf2(newSecurityAnswer, questionSalt, iterations, "PBKDF2WithHmacSHA512")
                }
                CryptoHelper.encryptAesGcm(masterKey, secondaryKeyQuestion, masterKeyIvByQuestion)
            } else {
                null
            }

            // 更新JSON
            json.put("masterKeyAlgo", "AES-256-GCM")
            if (!hideAlgorithm) {
                json.put("secondaryKeyAlgo", when (kdf) {
                    KdfAlgorithm.PBKDF2_SHA256 -> "PBKDF2-HMAC-SHA256"
                    KdfAlgorithm.PBKDF2_SHA512 -> "PBKDF2-HMAC-SHA512"
                })
            } else json.remove("secondaryKeyAlgo")

            if (!hideIterations) json.put("pbkdf2Iterations", iterations) else json.remove("pbkdf2Iterations")

            // 密码相关更新
            if (!newPassword.isNullOrBlank()) {
                json.put("passwordSalt", CryptoHelper.toBase64(passwordSalt))
                json.put("masterKeyIv", CryptoHelper.toBase64(masterKeyIv))
                json.put("encryptedMasterKey", CryptoHelper.toBase64(encryptedMasterKey))
            }

            // 密保相关更新
            if (encryptedMasterKeyByQuestion != null) {
                json.put("securityQuestion", newSecurityQuestion)
                json.put("questionSalt", CryptoHelper.toBase64(questionSalt))
                json.put("masterKeyIvByQuestion", CryptoHelper.toBase64(masterKeyIvByQuestion))
                json.put("encryptedMasterKeyByQuestion", CryptoHelper.toBase64(encryptedMasterKeyByQuestion))
            } else {
                json.remove("securityQuestion")
                json.remove("questionSalt")
                json.remove("masterKeyIvByQuestion")
                json.remove("encryptedMasterKeyByQuestion")
            }

            file.writeText(json.toString(2))
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    /**
     * 重置保险箱主密钥（保留所有数据）
     * 步骤：
     * 1. 用旧主密钥解密所有内容（文本、图片元数据、文件元数据）
     * 2. 用新主密钥重新加密文本内容
     * 3. 遍历所有图片/文件，用旧密钥解密文件数据，用新密钥重新加密并写回
     * 4. 更新图片/文件的 IV 信息
     * 5. 用新主密钥重新加密元数据，写入 JSON
     */
    fun resetVaultMasterKey(
        filePath: String,
        oldMasterKey: ByteArray,               // 旧主密钥（已解密）
        newMasterKeySeed: ByteArray,            // 新主密钥种子
        newPassword: String,
        newSecurityQuestion: String?,
        newSecurityAnswer: String?,
        kdf: KdfAlgorithm,
        iterations: Int,
        hideAlgorithm: Boolean,
        hideIterations: Boolean,
        onProgress: (String) -> Unit            // 进度回调
    ): Boolean {
        val file = File(filePath)
        if (!file.exists()) return false

        return try {
            // ---------- 第1步：读取并解密现有数据 ----------
            onProgress("正在解密主文件...")
            val json = JSONObject(file.readText())
            val displayName = json.getString("name")

            // 解密文本内容
            val oldContentIvBase64 = json.optString("encryptedContentIv")
            val oldEncryptedContentBase64 = json.optString("encryptedContent")
            val plainText = if (oldContentIvBase64.isNotBlank() && oldEncryptedContentBase64.isNotBlank()) {
                val iv = CryptoHelper.fromBase64(oldContentIvBase64)
                val encrypted = CryptoHelper.fromBase64(oldEncryptedContentBase64)
                String(CryptoHelper.decryptAesGcm(encrypted, oldMasterKey, iv))
            } else ""

            // 解密图片元数据
            val oldImages = mutableListOf<ImageInfo>()
            val oldEncryptedImagesBase64 = json.optString("encryptedImages")
            if (oldEncryptedImagesBase64.isNotBlank()) {
                val encryptedData = CryptoHelper.fromBase64(oldEncryptedImagesBase64)
                val jsonStr = decryptMetadata(encryptedData, oldMasterKey)
                if (jsonStr != null) {
                    val imagesArray = JSONArray(jsonStr)
                    for (i in 0 until imagesArray.length()) {
                        val obj = imagesArray.optJSONObject(i) ?: continue
                        val uuid = obj.optString("uuid", "")
                        val ivStr = obj.optString("iv", "")
                        val description = obj.optString("description", "")
                        if (uuid.isNotBlank() && ivStr.isNotBlank()) {
                            oldImages.add(ImageInfo(uuid, CryptoHelper.fromBase64(ivStr), description))
                        }
                    }
                }
            }

            // 解密文件元数据
            val oldFiles = mutableListOf<FileInfo>()
            val oldEncryptedFilesBase64 = json.optString("encryptedFiles")
            if (oldEncryptedFilesBase64.isNotBlank()) {
                val encryptedData = CryptoHelper.fromBase64(oldEncryptedFilesBase64)
                val jsonStr = decryptMetadata(encryptedData, oldMasterKey)
                if (jsonStr != null) {
                    val filesArray = JSONArray(jsonStr)
                    for (i in 0 until filesArray.length()) {
                        val obj = filesArray.optJSONObject(i) ?: continue
                        val uuid = obj.optString("uuid", "")
                        val ivStr = obj.optString("iv", "")
                        val originalName = obj.optString("originalName", "")
                        val size = obj.optLong("size", 0L)
                        val mimeType = obj.optString("mimeType", null)
                        if (uuid.isNotBlank() && ivStr.isNotBlank() && originalName.isNotBlank()) {
                            oldFiles.add(FileInfo(uuid, CryptoHelper.fromBase64(ivStr), originalName, size, mimeType))
                        }
                    }
                }
            }

            // ---------- 第2步：重新加密图片 ----------
            val newImages = mutableListOf<ImageInfo>()
            if (oldImages.isNotEmpty()) {
                onProgress("正在重新加密图片 (0/${oldImages.size})...")
                oldImages.forEachIndexed { index, img ->
                    val imageBytes = loadImage(oldMasterKey, img.uuid, img.iv)
                    if (imageBytes != null) {
                        // 用新密钥重新加密图片
                        val newIv = CryptoHelper.generateIv()
                        val encrypted = CryptoHelper.encryptAesGcm(imageBytes, newMasterKeySeed, newIv)
                        val imageFile = File(getImagesFolder(), img.uuid)
                        FileOutputStream(imageFile).use { out ->
                            out.write(encrypted)
                        }
                        newImages.add(ImageInfo(img.uuid, newIv, img.description))
                    } else {
                        // 如果图片损坏，跳过（或者可以选择保留原信息？但为了安全，最好跳过）
                    }
                    onProgress("正在重新加密图片 (${index+1}/${oldImages.size})...")
                }
            }

            // ---------- 第3步：重新加密文件 ----------
            val newFiles = mutableListOf<FileInfo>()
            if (oldFiles.isNotEmpty()) {
                onProgress("正在重新加密文件 (0/${oldFiles.size})...")
                oldFiles.forEachIndexed { index, fileInfo ->
                    val fileBytes = loadFile(oldMasterKey, fileInfo.uuid, fileInfo.iv)
                    if (fileBytes != null) {
                        val newIv = CryptoHelper.generateIv()
                        val encrypted = CryptoHelper.encryptAesGcm(fileBytes, newMasterKeySeed, newIv)
                        val fileFile = File(getFilesFolder(), fileInfo.uuid)
                        FileOutputStream(fileFile).use { out ->
                            out.write(encrypted)
                        }
                        newFiles.add(FileInfo(fileInfo.uuid, newIv, fileInfo.originalName, fileInfo.size, fileInfo.mimeType))
                    }
                    onProgress("正在重新加密文件 (${index+1}/${oldFiles.size})...")
                }
            }

            // ---------- 第4步：重新加密文本 ----------
            onProgress("正在重新加密文本...")
            val newContentIv = CryptoHelper.generateIv()
            val newEncryptedContent = CryptoHelper.encryptAesGcm(plainText.toByteArray(), newMasterKeySeed, newContentIv)

            // ---------- 第5步：重新加密元数据 ----------
            onProgress("正在重新加密元数据...")
            val newImagesArray = JSONArray()
            newImages.forEach { img ->
                newImagesArray.put(JSONObject().apply {
                    put("uuid", img.uuid)
                    put("iv", CryptoHelper.toBase64(img.iv))
                    put("description", img.description)
                })
            }
            val newEncryptedImages = encryptMetadata(newImagesArray.toString(), newMasterKeySeed)

            val newFilesArray = JSONArray()
            newFiles.forEach { fileInfo ->
                newFilesArray.put(JSONObject().apply {
                    put("uuid", fileInfo.uuid)
                    put("iv", CryptoHelper.toBase64(fileInfo.iv))
                    put("originalName", fileInfo.originalName)
                    put("size", fileInfo.size)
                    fileInfo.mimeType?.let { put("mimeType", it) }
                })
            }
            val newEncryptedFiles = encryptMetadata(newFilesArray.toString(), newMasterKeySeed)

            // ---------- 第6步：生成新的二级密钥并写入JSON ----------
            onProgress("正在生成新密钥并保存...")
            val passwordSalt = CryptoHelper.generateSalt()
            val questionSalt = CryptoHelper.generateSalt()
            val masterKeyIv = CryptoHelper.generateIv()
            val masterKeyIvByQuestion = CryptoHelper.generateIv()

            val secondaryKeyPassword = when (kdf) {
                KdfAlgorithm.PBKDF2_SHA256 -> CryptoHelper.deriveKeyPbkdf2(newPassword, passwordSalt, iterations, "PBKDF2WithHmacSHA256")
                KdfAlgorithm.PBKDF2_SHA512 -> CryptoHelper.deriveKeyPbkdf2(newPassword, passwordSalt, iterations, "PBKDF2WithHmacSHA512")
            }
            val secondaryKeyQuestion = if (!newSecurityQuestion.isNullOrBlank() && !newSecurityAnswer.isNullOrBlank()) {
                when (kdf) {
                    KdfAlgorithm.PBKDF2_SHA256 -> CryptoHelper.deriveKeyPbkdf2(newSecurityAnswer, questionSalt, iterations, "PBKDF2WithHmacSHA256")
                    KdfAlgorithm.PBKDF2_SHA512 -> CryptoHelper.deriveKeyPbkdf2(newSecurityAnswer, questionSalt, iterations, "PBKDF2WithHmacSHA512")
                }
            } else null

            val encryptedMasterKey = CryptoHelper.encryptAesGcm(newMasterKeySeed, secondaryKeyPassword, masterKeyIv)
            val encryptedMasterKeyByQuestion = secondaryKeyQuestion?.let {
                CryptoHelper.encryptAesGcm(newMasterKeySeed, it, masterKeyIvByQuestion)
            }

            // 构建新 JSON
            val newJson = JSONObject().apply {
                put("version", 1)
                put("name", displayName)
                put("masterKeyAlgo", "AES-256-GCM")
                if (!hideAlgorithm) {
                    put("secondaryKeyAlgo", when (kdf) {
                        KdfAlgorithm.PBKDF2_SHA256 -> "PBKDF2-HMAC-SHA256"
                        KdfAlgorithm.PBKDF2_SHA512 -> "PBKDF2-HMAC-SHA512"
                    })
                }
                if (!hideIterations) put("pbkdf2Iterations", iterations)
                put("passwordSalt", CryptoHelper.toBase64(passwordSalt))
                put("masterKeyIv", CryptoHelper.toBase64(masterKeyIv))
                put("encryptedMasterKey", CryptoHelper.toBase64(encryptedMasterKey))

                if (encryptedMasterKeyByQuestion != null) {
                    put("securityQuestion", newSecurityQuestion)
                    put("questionSalt", CryptoHelper.toBase64(questionSalt))
                    put("masterKeyIvByQuestion", CryptoHelper.toBase64(masterKeyIvByQuestion))
                    put("encryptedMasterKeyByQuestion", CryptoHelper.toBase64(encryptedMasterKeyByQuestion))
                }

                put("encryptedContentIv", CryptoHelper.toBase64(newContentIv))
                put("encryptedContent", CryptoHelper.toBase64(newEncryptedContent))
                put("encryptedImages", CryptoHelper.toBase64(newEncryptedImages))
                put("encryptedFiles", CryptoHelper.toBase64(newEncryptedFiles))
            }

            file.writeText(newJson.toString(2))
            onProgress("重置完成！")
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    // ===================== 保险箱销毁/重命名/删除 =====================
    // 销毁所有保险箱（覆写数据后删除，增强安全性）
    fun destroyAllVaults(): Int {
        val folder = getRootFolder() ?: return 0
        val files = folder.listFiles { file -> file.extension == "nl" } ?: return 0
        var successCount = 0
        val random = SecureRandom()

        files.forEach { file ->
            try {
                val originalSize = file.length().toInt()
                if (originalSize == 0) {
                    if (file.delete()) successCount++
                    return@forEach
                }
                // 覆写数据（防恢复）
                file.writeBytes(ByteArray(originalSize * 2).also { random.nextBytes(it) })
                file.writeBytes(ByteArray(originalSize * 4).also { random.nextBytes(it) })
                if (file.delete()) successCount++
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        return successCount
    }

    // 更新保险箱名称和文件名
    fun updateVaultNameAndFile(
        oldFilePath: String,
        newDisplayName: String,
        newFileName: String
    ): String? {
        val oldFile = File(oldFilePath)
        if (!oldFile.exists()) return null

        val folder = oldFile.parentFile ?: return null
        val safeFileName = if (newFileName.endsWith(".nl")) newFileName else "$newFileName.nl"
        val newFile = File(folder, safeFileName)

        if (oldFile.absolutePath != newFile.absolutePath && newFile.exists()) return null

        return try {
            val json = JSONObject(oldFile.readText())
            json.put("name", newDisplayName)

            if (oldFile.absolutePath != newFile.absolutePath) {
                newFile.writeText(json.toString(2))
                oldFile.delete()
                newFile.absolutePath
            } else {
                oldFile.writeText(json.toString(2))
                oldFile.absolutePath
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    // 删除单个保险箱文件
    fun deleteVaultFile(filePath: String): Boolean {
        return try {
            val file = File(filePath)
            file.exists() && file.delete()
        } catch (e: Exception) {
            false
        }
    }
}