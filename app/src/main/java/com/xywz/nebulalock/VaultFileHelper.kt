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

object VaultFileHelper {

    private const val FOLDER_NAME = "NebulaLock"
    private const val IMAGES_SUBFOLDER = "images"
    private const val FILES_SUBFOLDER = "files"

    // 获取根目录
    fun getRootFolder(): File? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val root = Environment.getExternalStorageDirectory()
            val folder = File(root, FOLDER_NAME)
            if (!folder.exists() && !folder.mkdirs()) {
                return null
            }
            folder
        } else {
            val root = Environment.getExternalStorageDirectory()
            val folder = File(root, FOLDER_NAME)
            if (!folder.exists() && !folder.mkdirs()) {
                return null
            }
            folder
        }
    }

    // 获取图片存储目录
    fun getImagesFolder(): File? {
        val root = getRootFolder() ?: return null
        val imagesFolder = File(root, IMAGES_SUBFOLDER)
        if (!imagesFolder.exists()) {
            imagesFolder.mkdirs()
        }
        return imagesFolder
    }

    // 获取文件存储目录
    fun getFilesFolder(): File? {
        val root = getRootFolder() ?: return null
        val filesFolder = File(root, FILES_SUBFOLDER)
        if (!filesFolder.exists()) {
            filesFolder.mkdirs()
        }
        return filesFolder
    }

    // 创建新保险箱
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

        val passwordSalt = CryptoHelper.generateSalt()
        val questionSalt = CryptoHelper.generateSalt()
        val masterKeyIv = CryptoHelper.generateIv()
        val masterKeyIvByQuestion = CryptoHelper.generateIv()
        val contentIv = CryptoHelper.generateIv()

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

        val masterKey = masterKeySeed
        val encryptedMasterKey = CryptoHelper.encryptAesGcm(masterKey, secondaryKeyPassword, masterKeyIv)
        val encryptedMasterKeyByQuestion = secondaryKeyQuestion?.let {
            CryptoHelper.encryptAesGcm(masterKey, it, masterKeyIvByQuestion)
        }

        val json = JSONObject().apply {
            put("version", 1)
            put("name", displayName)
            put("masterKeyAlgo", "AES-256-GCM")
            if (!hideAlgorithm) {
                put("secondaryKeyAlgo", when (kdf) {
                    KdfAlgorithm.PBKDF2_SHA256 -> "PBKDF2-HMAC-SHA256"
                    KdfAlgorithm.PBKDF2_SHA512 -> "PBKDF2-HMAC-SHA512"
                })
            }
            if (!hideIterations) {
                put("pbkdf2Iterations", iterations)
            }
            put("passwordSalt", CryptoHelper.toBase64(passwordSalt))
            put("masterKeyIv", CryptoHelper.toBase64(masterKeyIv))
            put("encryptedMasterKey", CryptoHelper.toBase64(encryptedMasterKey))

            if (secondaryKeyQuestion != null) {
                put("securityQuestion", securityQuestion)
                put("questionSalt", CryptoHelper.toBase64(questionSalt))
                put("masterKeyIvByQuestion", CryptoHelper.toBase64(masterKeyIvByQuestion))
                put("encryptedMasterKeyByQuestion", CryptoHelper.toBase64(encryptedMasterKeyByQuestion!!))
            }

            put("encryptedContentIv", CryptoHelper.toBase64(contentIv))
            put("encryptedContent", "")
            put("images", JSONArray())
            put("files", JSONArray())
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

    // 解析保险箱文件
    fun parseVaultFile(file: File): VaultInfo? {
        return try {
            val content = file.readText()
            val json = JSONObject(content)
            val name = json.optString("name").takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
            val hasAlgorithm = json.has("secondaryKeyAlgo")
            val hasIterations = json.has("pbkdf2Iterations")
            val algorithm = if (hasAlgorithm) json.getString("secondaryKeyAlgo") else null
            val iterations = if (hasIterations) json.getInt("pbkdf2Iterations") else null
            val lastModified = file.lastModified()
            val securityQuestion = json.optString("securityQuestion").takeIf { it.isNotBlank() }
            VaultInfo(
                filePath = file.absolutePath,
                displayName = name,
                hasAlgorithm = hasAlgorithm,
                hasIterations = hasIterations,
                algorithm = algorithm,
                iterations = iterations,
                lastModified = lastModified,
                securityQuestion = securityQuestion
            )
        } catch (e: JSONException) {
            e.printStackTrace()
            null
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    // 扫描保险箱
    fun scanVaults(): List<VaultInfo> {
        val folder = getRootFolder() ?: return emptyList()
        return folder.listFiles { file -> file.extension == "nl" }
            ?.mapNotNull { parseVaultFile(it) }
            ?.sortedBy { it.displayName } ?: emptyList()
    }

    // 更新保险箱内容（文本、图片、文件附件）
    fun updateVaultContentWithAttachments(
        filePath: String,
        newEncryptedContent: ByteArray,
        newIv: ByteArray,
        images: List<ImageInfo>,
        files: List<FileInfo>
    ): Boolean {
        val file = File(filePath)
        if (!file.exists()) return false

        return try {
            val json = JSONObject(file.readText())
            json.put("encryptedContent", CryptoHelper.toBase64(newEncryptedContent))
            json.put("encryptedContentIv", CryptoHelper.toBase64(newIv))

            val imagesArray = JSONArray()
            images.forEach { img ->
                val obj = JSONObject().apply {
                    put("uuid", img.uuid)
                    put("iv", CryptoHelper.toBase64(img.iv))
                    put("description", img.description)
                }
                imagesArray.put(obj)
            }
            json.put("images", imagesArray)

            val filesArray = JSONArray()
            files.forEach { fileInfo ->
                val obj = JSONObject().apply {
                    put("uuid", fileInfo.uuid)
                    put("iv", CryptoHelper.toBase64(fileInfo.iv))
                    put("originalName", fileInfo.originalName)
                    put("size", fileInfo.size)
                    fileInfo.mimeType?.let { put("mimeType", it) }
                }
                filesArray.put(obj)
            }
            json.put("files", filesArray)

            file.writeText(json.toString(2))
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    // 兼容旧版：只更新文本和图片
    fun updateVaultContent(
        filePath: String,
        newEncryptedContent: ByteArray,
        newIv: ByteArray,
        images: List<ImageInfo>
    ): Boolean {
        return updateVaultContentWithAttachments(filePath, newEncryptedContent, newIv, images, emptyList())
    }

    // 保存图片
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

    // ========== 新增：文件附件操作 ==========

    // 保存通用文件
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

    // 更新保险箱凭证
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

            val encryptedMasterKey = if (!newPassword.isNullOrBlank()) {
                val secondaryKeyPassword = when (kdf) {
                    KdfAlgorithm.PBKDF2_SHA256 -> CryptoHelper.deriveKeyPbkdf2(newPassword, passwordSalt, iterations, "PBKDF2WithHmacSHA256")
                    KdfAlgorithm.PBKDF2_SHA512 -> CryptoHelper.deriveKeyPbkdf2(newPassword, passwordSalt, iterations, "PBKDF2WithHmacSHA512")
                }
                CryptoHelper.encryptAesGcm(masterKey, secondaryKeyPassword, masterKeyIv)
            } else {
                CryptoHelper.fromBase64(json.getString("encryptedMasterKey"))
            }

            val encryptedMasterKeyByQuestion = if (!newSecurityQuestion.isNullOrBlank() && !newSecurityAnswer.isNullOrBlank()) {
                val secondaryKeyQuestion = when (kdf) {
                    KdfAlgorithm.PBKDF2_SHA256 -> CryptoHelper.deriveKeyPbkdf2(newSecurityAnswer, questionSalt, iterations, "PBKDF2WithHmacSHA256")
                    KdfAlgorithm.PBKDF2_SHA512 -> CryptoHelper.deriveKeyPbkdf2(newSecurityAnswer, questionSalt, iterations, "PBKDF2WithHmacSHA512")
                }
                CryptoHelper.encryptAesGcm(masterKey, secondaryKeyQuestion, masterKeyIvByQuestion)
            } else {
                null
            }

            json.put("masterKeyAlgo", "AES-256-GCM")
            if (!hideAlgorithm) {
                json.put("secondaryKeyAlgo", when (kdf) {
                    KdfAlgorithm.PBKDF2_SHA256 -> "PBKDF2-HMAC-SHA256"
                    KdfAlgorithm.PBKDF2_SHA512 -> "PBKDF2-HMAC-SHA512"
                })
            } else {
                json.remove("secondaryKeyAlgo")
            }
            if (!hideIterations) {
                json.put("pbkdf2Iterations", iterations)
            } else {
                json.remove("pbkdf2Iterations")
            }

            if (!newPassword.isNullOrBlank()) {
                json.put("passwordSalt", CryptoHelper.toBase64(passwordSalt))
                json.put("masterKeyIv", CryptoHelper.toBase64(masterKeyIv))
                json.put("encryptedMasterKey", CryptoHelper.toBase64(encryptedMasterKey))
            }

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

    // 重置保险箱主密钥
    fun resetVaultMasterKey(
        filePath: String,
        newMasterKeySeed: ByteArray,
        newPassword: String,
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
            val contentIv = CryptoHelper.generateIv()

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

            json.put("name", displayName)
            json.put("masterKeyAlgo", "AES-256-GCM")
            if (!hideAlgorithm) {
                json.put("secondaryKeyAlgo", when (kdf) {
                    KdfAlgorithm.PBKDF2_SHA256 -> "PBKDF2-HMAC-SHA256"
                    KdfAlgorithm.PBKDF2_SHA512 -> "PBKDF2-HMAC-SHA512"
                })
            } else {
                json.remove("secondaryKeyAlgo")
            }
            if (!hideIterations) {
                json.put("pbkdf2Iterations", iterations)
            } else {
                json.remove("pbkdf2Iterations")
            }
            json.put("passwordSalt", CryptoHelper.toBase64(passwordSalt))
            json.put("masterKeyIv", CryptoHelper.toBase64(masterKeyIv))
            json.put("encryptedMasterKey", CryptoHelper.toBase64(encryptedMasterKey))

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

            json.put("encryptedContentIv", CryptoHelper.toBase64(contentIv))
            json.put("encryptedContent", "")
            json.put("images", JSONArray())
            json.put("files", JSONArray())

            file.writeText(json.toString(2))
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    // 销毁所有保险箱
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

                val firstSize = originalSize * 2
                val firstData = ByteArray(firstSize).also { random.nextBytes(it) }
                file.writeBytes(firstData)

                val secondSize = originalSize * 4
                val secondData = ByteArray(secondSize).also { random.nextBytes(it) }
                file.writeBytes(secondData)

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

        if (oldFile.absolutePath != newFile.absolutePath && newFile.exists()) {
            return null
        }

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

    // 删除保险箱文件
    fun deleteVaultFile(filePath: String): Boolean {
        return try {
            val file = File(filePath)
            if (file.exists()) {
                file.delete()
            } else false
        } catch (e: Exception) {
            false
        }
    }
}