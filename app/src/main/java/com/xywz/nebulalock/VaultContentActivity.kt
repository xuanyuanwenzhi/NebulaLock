package com.xywz.nebulalock

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.xywz.nebulalock.ui.theme.NebulaLockTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*

// 导入项目中的类
import com.xywz.nebulalock.BaseActivity
import com.xywz.nebulalock.ImageInfo
import com.xywz.nebulalock.FileInfo
import com.xywz.nebulalock.CryptoHelper
import com.xywz.nebulalock.VaultFileHelper

// 全局样式常量
private val PageBg = Color(0xFF0B1020)
private val CardBg = Color(0xFF151C31)
private val TitleColor = Color(0xFFF5F7FF)
private val BodyColor = Color(0xFF9EA7C3)
private val Accent = Color(0xFF7C8CFF)
private val ErrorColor = Color(0xFFEF4444)

class VaultContentActivity : BaseActivity() {

    private lateinit var filePath: String
    private lateinit var masterKey: ByteArray
    private var contentIv: ByteArray = ByteArray(0)
    private lateinit var photoUri: Uri

    // 相机权限请求 Launcher
    private val cameraPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
        if (isGranted) {
            takePhoto()
        } else {
            Toast.makeText(this, "相机权限被拒绝，无法拍照", Toast.LENGTH_SHORT).show()
        }
    }

    // 拍照 Launcher
    private val takePictureLauncher = registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (success) {
            try {
                val imageBytes = contentResolver.openInputStream(photoUri)?.use { it.readBytes() }
                if (imageBytes != null) {
                    GlobalScope.launch(Dispatchers.IO) {
                        val imageInfo = VaultFileHelper.saveImage(masterKey, imageBytes)
                        imageInfo?.let { info ->
                            runOnUiThread {
                                onImageAdded?.invoke(info)
                            }
                        }
                    }
                } else {
                    Toast.makeText(this, "读取照片失败", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                e.printStackTrace()
                Toast.makeText(this, "保存照片失败: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                // 删除临时文件
                contentResolver.delete(photoUri, null, null)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 解析传入的参数
        filePath = intent.getStringExtra("file_path") ?: run {
            Toast.makeText(this, "文件路径错误", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val masterKeyBase64 = intent.getStringExtra("master_key") ?: run {
            Toast.makeText(this, "密钥错误", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        masterKey = try {
            CryptoHelper.fromBase64(masterKeyBase64)
        } catch (e: Exception) {
            Toast.makeText(this, "密钥解析失败", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        // 读取现有内容（文本 + 图片 + 文件）
        val (initialContent, initialIv, initialImages, initialFiles) = try {
            val file = File(filePath)
            if (!file.exists()) {
                Quadruple("", ByteArray(0), emptyList<ImageInfo>(), emptyList<FileInfo>())
            } else {
                val json = JSONObject(file.readText())
                val contentIvBase64 = json.optString("encryptedContentIv", "")
                val encryptedContentBase64 = json.optString("encryptedContent", "")

                // 解密文本内容
                val (content, iv) = if (contentIvBase64.isNotBlank() && encryptedContentBase64.isNotBlank()) {
                    val ivBytes = CryptoHelper.fromBase64(contentIvBase64)
                    val encryptedBytes = CryptoHelper.fromBase64(encryptedContentBase64)
                    val decryptedBytes = CryptoHelper.decryptAesGcm(encryptedBytes, masterKey, ivBytes)
                    Pair(String(decryptedBytes), ivBytes)
                } else {
                    Pair("", ByteArray(0))
                }

                // ========== 解析图片列表（优先尝试加密字段） ==========
                val images = mutableListOf<ImageInfo>()
                val encryptedImagesBase64 = json.optString("encryptedImages", null)
                if (encryptedImagesBase64 != null) {
                    // 新格式：解密 encryptedImages
                    val encryptedData = CryptoHelper.fromBase64(encryptedImagesBase64)
                    val jsonStr = decryptMetadata(encryptedData, masterKey)
                    if (jsonStr != null) {
                        val imagesArray = JSONArray(jsonStr)
                        for (i in 0 until imagesArray.length()) {
                            val obj = imagesArray.optJSONObject(i) ?: continue
                            val uuid = obj.optString("uuid", "")
                            val ivStr = obj.optString("iv", "")
                            if (uuid.isBlank() || ivStr.isBlank()) continue
                            val ivBytes = CryptoHelper.fromBase64(ivStr)
                            val description = obj.optString("description", "")
                            images.add(ImageInfo(uuid, ivBytes, description))
                        }
                    }
                } else {
                    // 旧格式：从 images 字段读取
                    val imagesArray = json.optJSONArray("images")
                    if (imagesArray != null) {
                        for (i in 0 until imagesArray.length()) {
                            val obj = imagesArray.optJSONObject(i) ?: continue
                            val uuid = obj.optString("uuid", "")
                            val ivStr = obj.optString("iv", "")
                            if (uuid.isBlank() || ivStr.isBlank()) continue
                            val ivBytes = CryptoHelper.fromBase64(ivStr)
                            val description = obj.optString("description", "")
                            images.add(ImageInfo(uuid, ivBytes, description))
                        }
                    }
                }

                // ========== 解析文件列表（优先尝试加密字段） ==========
                val files = mutableListOf<FileInfo>()
                val encryptedFilesBase64 = json.optString("encryptedFiles", null)
                if (encryptedFilesBase64 != null) {
                    val encryptedData = CryptoHelper.fromBase64(encryptedFilesBase64)
                    val jsonStr = decryptMetadata(encryptedData, masterKey)
                    if (jsonStr != null) {
                        val filesArray = JSONArray(jsonStr)
                        for (i in 0 until filesArray.length()) {
                            val obj = filesArray.optJSONObject(i) ?: continue
                            val uuid = obj.optString("uuid", "")
                            val ivStr = obj.optString("iv", "")
                            val originalName = obj.optString("originalName", "")
                            val size = obj.optLong("size", 0L)
                            val mimeType = obj.optString("mimeType", null)
                            if (uuid.isBlank() || ivStr.isBlank() || originalName.isBlank()) continue
                            val ivBytes = CryptoHelper.fromBase64(ivStr)
                            files.add(FileInfo(uuid, ivBytes, originalName, size, mimeType))
                        }
                    }
                } else {
                    // 旧格式：从 files 字段读取
                    val filesArray = json.optJSONArray("files")
                    if (filesArray != null) {
                        for (i in 0 until filesArray.length()) {
                            val obj = filesArray.optJSONObject(i) ?: continue
                            val uuid = obj.optString("uuid", "")
                            val ivStr = obj.optString("iv", "")
                            val originalName = obj.optString("originalName", "")
                            val size = obj.optLong("size", 0L)
                            val mimeType = obj.optString("mimeType", null)
                            if (uuid.isBlank() || ivStr.isBlank() || originalName.isBlank()) continue
                            val ivBytes = CryptoHelper.fromBase64(ivStr)
                            files.add(FileInfo(uuid, ivBytes, originalName, size, mimeType))
                        }
                    }
                }

                Quadruple(content, iv, images, files)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            Quadruple("", ByteArray(0), emptyList(), emptyList())
        }

        contentIv = initialIv

        // 设置Compose界面
        setContent {
            NebulaLockTheme {
                VaultContentScreen(
                    initialContent = initialContent,
                    initialImages = initialImages,
                    initialFiles = initialFiles,
                    masterKey = masterKey,
                    filePath = filePath,
                    onSave = { newContent, newImages, newFiles ->
                        saveContent(newContent, newImages, newFiles)
                    },
                    onTakePhoto = { takePhoto() }
                )
            }
        }
    }

    /**
     * 解密元数据（IV + 密文 -> JSON字符串）
     */
    private fun decryptMetadata(encryptedData: ByteArray, key: ByteArray): String? {
        return try {
            val iv = encryptedData.sliceArray(0..11)          // 前12字节是IV
            val ciphertext = encryptedData.sliceArray(12 until encryptedData.size)
            val decrypted = CryptoHelper.decryptAesGcm(ciphertext, key, iv)
            String(decrypted)
        } catch (e: Exception) {
            null
        }
    }

    // 自定义四元组数据类（替代原版的Triple，支持4个参数）
    private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    // 创建临时图片文件（FileProvider 必备）
    private fun createImageFile(): File {
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val imageFileName = "JPEG_${timeStamp}_"
        val storageDir = getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: filesDir
        return File.createTempFile(imageFileName, ".jpg", storageDir)
    }

    // 拍照核心逻辑
    private fun takePhoto() {
        // 检查相机权限
        val permission = android.Manifest.permission.CAMERA
        if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
            cameraPermissionLauncher.launch(permission)
            return
        }

        // 创建临时文件并获取 FileProvider URI
        val photoFile = createImageFile()
        photoUri = FileProvider.getUriForFile(this, "$packageName.fileprovider", photoFile)
        takePictureLauncher.launch(photoUri)
    }

    // 图片添加回调（通知Composable更新列表）
    var onImageAdded: ((ImageInfo) -> Unit)? = null

    // 保存保险箱内容（支持图片和文件）
    private fun saveContent(newContent: String, images: List<ImageInfo>, files: List<FileInfo>) {
        try {
            val newIv = CryptoHelper.generateIv()
            val encrypted = CryptoHelper.encryptAesGcm(newContent.toByteArray(), masterKey, newIv)
            // 注意：updateVaultContentWithAttachments 现在需要传入 masterKey 用于加密元数据
            val success = VaultFileHelper.updateVaultContentWithAttachments(
                filePath, encrypted, newIv, images, files, masterKey
            )

            runOnUiThread {
                if (success) {
                    Toast.makeText(this, "保存成功", Toast.LENGTH_SHORT).show()
                    finish()
                } else {
                    Toast.makeText(this, "保存失败", Toast.LENGTH_SHORT).show()
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            runOnUiThread {
                Toast.makeText(this, "保存失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }
}

// ========== Composable 核心界面 ==========
// 以下所有 Compose 函数与原版完全相同，无需修改
@Composable
fun VaultContentScreen(
    initialContent: String,
    initialImages: List<ImageInfo>,
    initialFiles: List<FileInfo>,
    masterKey: ByteArray,
    filePath: String,
    onSave: (String, List<ImageInfo>, List<FileInfo>) -> Unit,
    onTakePhoto: () -> Unit
) {
    val context = LocalContext.current
    var text by remember { mutableStateOf(initialContent) }
    var images by remember { mutableStateOf(initialImages) }
    var files by remember { mutableStateOf(initialFiles) }
    val scope = rememberCoroutineScope()
    var previewImageInfo by remember { mutableStateOf<ImageInfo?>(null) }
    var fileToExport by remember { mutableStateOf<FileInfo?>(null) }

    // 接收从Activity添加的图片
    LaunchedEffect(Unit) {
        (context as? VaultContentActivity)?.onImageAdded = { imageInfo ->
            images = images + imageInfo
        }
    }

    // 图片选择器
    val pickImageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let {
            scope.launch(Dispatchers.IO) {
                try {
                    val inputStream = context.contentResolver.openInputStream(uri)
                    val imageBytes = inputStream?.readBytes()
                    inputStream?.close()

                    imageBytes?.let { bytes ->
                        val imageInfo = VaultFileHelper.saveImage(masterKey, bytes)
                        imageInfo?.let { info ->
                            withContext(Dispatchers.Main) {
                                images = images + info
                            }
                        } ?: run {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "图片保存失败", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "选择图片失败", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    // 通用文件选择器
    val pickFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let {
            scope.launch(Dispatchers.IO) {
                try {
                    val inputStream = context.contentResolver.openInputStream(uri)
                    val fileBytes = inputStream?.readBytes()
                    inputStream?.close()

                    // 获取文件名和MIME类型
                    val fileName = getFileNameFromUri(context, uri) ?: "unknown_file"
                    val mimeType = context.contentResolver.getType(uri)

                    fileBytes?.let { bytes ->
                        val fileInfo = VaultFileHelper.saveFile(masterKey, bytes, fileName, mimeType)
                        fileInfo?.let { info ->
                            withContext(Dispatchers.Main) {
                                files = files + info
                            }
                        } ?: run {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "文件保存失败", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "选择文件失败", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    // 主布局
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PageBg)
            .statusBarsPadding()
            .padding(16.dp)
    ) {
        // 图片缩略图行
        if (images.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp)
            ) {
                items(images, key = { it.uuid }) { imageInfo ->
                    ImageThumbnail(
                        imageInfo = imageInfo,
                        masterKey = masterKey,
                        onDelete = {
                            scope.launch(Dispatchers.IO) {
                                VaultFileHelper.deleteImage(imageInfo.uuid)
                                withContext(Dispatchers.Main) {
                                    images = images.filter { it.uuid != imageInfo.uuid }
                                }
                            }
                        },
                        onClick = {
                            previewImageInfo = imageInfo
                        }
                    )
                }
            }
        }

        // 文件附件列表
        if (files.isNotEmpty()) {
            Text(
                text = "文件附件",
                color = TitleColor,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 200.dp)
                    .padding(bottom = 16.dp)
            ) {
                items(files, key = { it.uuid }) { fileInfo ->
                    FileItem(
                        fileInfo = fileInfo,
                        onDelete = {
                            scope.launch(Dispatchers.IO) {
                                VaultFileHelper.deleteFile(fileInfo.uuid)
                                withContext(Dispatchers.Main) {
                                    files = files.filter { it.uuid != fileInfo.uuid }
                                }
                            }
                        },
                        onExport = { fileToExport = fileInfo }
                    )
                }
            }
        }

        // 操作按钮行（图片/拍照/文件）
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { pickImageLauncher.launch("image/*") },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Accent)
            ) {
                Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("图片")
            }

            Button(
                onClick = onTakePhoto,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Accent)
            ) {
                Icon(Icons.Outlined.PhotoCamera, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("拍照")
            }

            Button(
                onClick = { pickFileLauncher.launch("*/*") },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Accent)
            ) {
                Icon(Icons.Outlined.AttachFile, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("文件")
            }
        }

        Spacer(Modifier.height(8.dp))

        // 文本编辑区域
        BasicTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(CardBg, shape = MaterialTheme.shapes.medium)
                .padding(16.dp),
            textStyle = TextStyle(color = TitleColor),
            decorationBox = { innerTextField ->
                Box(modifier = Modifier.fillMaxSize()) {
                    if (text.isEmpty()) {
                        Text("在此输入内容...", color = BodyColor)
                    }
                    innerTextField()
                }
            }
        )

        // 保存按钮
        Button(
            onClick = { onSave(text, images, files) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Accent,
                contentColor = Color.White
            )
        ) {
            Text("保存并退出")
        }
    }

    // 图片预览对话框
    previewImageInfo?.let { info ->
        ImagePreviewDialog(
            imageInfo = info,
            masterKey = masterKey,
            onDismiss = { previewImageInfo = null },
            onExport = { bytes ->
                scope.launch(Dispatchers.IO) {
                    saveImageToGallery(context, bytes)
                }
            }
        )
    }

    // 文件导出/分享对话框
    fileToExport?.let { fileInfo ->
        FileExportDialog(
            fileInfo = fileInfo,
            masterKey = masterKey,
            onDismiss = { fileToExport = null },
            onShare = { bytes, mimeType ->
                shareFile(context, bytes, fileInfo.originalName, mimeType)
            },
            onSave = { bytes ->
                scope.launch(Dispatchers.IO) {
                    saveFileToDownloads(context, bytes, fileInfo.originalName)
                }
            }
        )
    }
}

// ========== 图片缩略图组件 ==========
@Composable
fun ImageThumbnail(
    imageInfo: ImageInfo,
    masterKey: ByteArray,
    onDelete: () -> Unit,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember { mutableStateOf(true) }

    // 异步加载图片
    LaunchedEffect(imageInfo.uuid) {
        isLoading = true
        withContext(Dispatchers.IO) {
            val bytes = VaultFileHelper.loadImage(masterKey, imageInfo.uuid, imageInfo.iv)
            if (bytes != null) {
                val options = BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, this)
                    inSampleSize = calculateInSampleSize(this, 200, 200)
                    inJustDecodeBounds = false
                }
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                withContext(Dispatchers.Main) {
                    bitmap = bmp
                }
            }
        }
        isLoading = false
    }

    Box(
        modifier = Modifier
            .size(100.dp)
            .background(CardBg, shape = RoundedCornerShape(8.dp))
    ) {
        when {
            bitmap != null -> {
                Image(
                    bitmap = bitmap!!.asImageBitmap(),
                    contentDescription = "图片缩略图",
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable { onClick() },
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop
                )
            }
            !isLoading -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text("图片加载失败", color = BodyColor, fontSize = MaterialTheme.typography.labelSmall.fontSize)
                }
            }
            else -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = Accent, modifier = Modifier.size(24.dp))
                }
            }
        }

        // 删除按钮
        IconButton(
            onClick = onDelete,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(24.dp)
                .background(Color.Black.copy(alpha = 0.5f), CircleShape)
        ) {
            Icon(
                Icons.Outlined.Close,
                contentDescription = "删除图片",
                tint = Color.White,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

// ========== 图片预览对话框 ==========
@Composable
fun ImagePreviewDialog(
    imageInfo: ImageInfo,
    masterKey: ByteArray,
    onDismiss: () -> Unit,
    onExport: (ByteArray) -> Unit
) {
    val context = LocalContext.current
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var fullImageBytes by remember { mutableStateOf<ByteArray?>(null) }
    var isLoading by remember { mutableStateOf(true) }

    // 缩放平移状态
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val transformableState = rememberTransformableState { zoomChange, panChange, rotationChange ->
        scale = (scale * zoomChange).coerceIn(1f, 8f) // 限制缩放范围1-8倍
        val newOffsetX = (offset.x + panChange.x * scale).coerceIn(-500f, 500f)
        val newOffsetY = (offset.y + panChange.y * scale).coerceIn(-500f, 500f)
        offset = Offset(newOffsetX, newOffsetY)
    }

    // 加载完整图片
    LaunchedEffect(imageInfo.uuid) {
        isLoading = true
        withContext(Dispatchers.IO) {
            val bytes = VaultFileHelper.loadImage(masterKey, imageInfo.uuid, imageInfo.iv)
            if (bytes != null) {
                fullImageBytes = bytes
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                withContext(Dispatchers.Main) {
                    bitmap = bmp
                }
            }
        }
        isLoading = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        title = { Text("图片预览", color = TitleColor) },
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(300.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isLoading) {
                    CircularProgressIndicator(color = Accent)
                } else if (bitmap != null) {
                    Image(
                        bitmap = bitmap!!.asImageBitmap(),
                        contentDescription = "图片预览",
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offset.x,
                                translationY = offset.y
                            )
                            .transformable(transformableState),
                        contentScale = androidx.compose.ui.layout.ContentScale.Fit
                    )
                } else {
                    Text("图片加载失败", color = BodyColor)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    fullImageBytes?.let { bytes ->
                        onExport(bytes)
                    }
                    onDismiss()
                },
                enabled = fullImageBytes != null
            ) {
                Icon(Icons.Outlined.Save, contentDescription = "保存图片", tint = Accent)
                Spacer(Modifier.width(8.dp))
                Text("保存到手机", color = TitleColor)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = BodyColor)
            }
        }
    )
}

// ========== 文件列表项组件 ==========
@Composable
fun FileItem(
    fileInfo: FileInfo,
    onDelete: () -> Unit,
    onExport: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = CardBg,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onExport() }
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Outlined.Description,
                contentDescription = "文件图标",
                tint = Accent,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = fileInfo.originalName,
                    color = TitleColor,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1
                )
                Text(
                    text = formatFileSize(fileInfo.size),
                    color = BodyColor,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Outlined.Delete,
                    contentDescription = "删除文件",
                    tint = ErrorColor
                )
            }
        }
    }
}

// ========== 文件导出对话框 ==========
@Composable
fun FileExportDialog(
    fileInfo: FileInfo,
    masterKey: ByteArray,
    onDismiss: () -> Unit,
    onShare: (ByteArray, String?) -> Unit,
    onSave: (ByteArray) -> Unit
) {
    val context = LocalContext.current
    var isLoading by remember { mutableStateOf(false) }
    var fileBytes by remember { mutableStateOf<ByteArray?>(null) }

    // 加载文件数据
    LaunchedEffect(fileInfo.uuid) {
        isLoading = true
        withContext(Dispatchers.IO) {
            val bytes = VaultFileHelper.loadFile(masterKey, fileInfo.uuid, fileInfo.iv)
            fileBytes = bytes
        }
        isLoading = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        title = { Text("文件操作", color = TitleColor) },
        text = {
            if (isLoading) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = Accent)
                }
            } else {
                Column {
                    Text(
                        text = fileInfo.originalName,
                        color = TitleColor,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1
                    )
                    Text(
                        text = formatFileSize(fileInfo.size),
                        color = BodyColor,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    fileBytes?.let { bytes ->
                        onShare(bytes, fileInfo.mimeType)
                    }
                    onDismiss()
                },
                enabled = fileBytes != null && !isLoading
            ) {
                Icon(Icons.Outlined.Share, contentDescription = "分享文件", tint = Accent)
                Spacer(Modifier.width(8.dp))
                Text("分享", color = TitleColor)
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    fileBytes?.let { bytes ->
                        onSave(bytes)
                    }
                    onDismiss()
                },
                enabled = fileBytes != null && !isLoading
            ) {
                Icon(Icons.Outlined.Download, contentDescription = "保存文件", tint = Accent)
                Spacer(Modifier.width(8.dp))
                Text("保存到手机", color = TitleColor)
            }
        }
    )
}

// ========== 工具函数 ==========
/**
 * 从Uri获取文件名
 */
private fun getFileNameFromUri(context: Context, uri: Uri): String? {
    val cursor = context.contentResolver.query(uri, null, null, null, null)
    return cursor?.use {
        val nameIndex = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
        if (nameIndex != -1 && it.moveToFirst()) it.getString(nameIndex) else uri.lastPathSegment
    }
}

/**
 * 格式化文件大小（B/KB/MB）
 */
private fun formatFileSize(size: Long): String {
    val kb = size / 1024
    val mb = kb / 1024
    return when {
        mb > 0 -> String.format("%.1f MB", mb.toFloat())
        kb > 0 -> String.format("%.0f KB", kb.toFloat())
        else -> "$size B"
    }
}

/**
 * 保存图片到系统相册
 */
private fun saveImageToGallery(context: Context, imageBytes: ByteArray) {
    try {
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val imageFileName = "NebulaLock_$timeStamp.jpg"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, imageFileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/NebulaLock")
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
            uri?.let {
                resolver.openOutputStream(it)?.use { out ->
                    out.write(imageBytes)
                }
                (context as? Activity)?.runOnUiThread {
                    Toast.makeText(context, "已保存到 图片/NebulaLock", Toast.LENGTH_LONG).show()
                }
                return
            }
        } else {
            // 适配Android Q以下版本
            if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
                (context as? Activity)?.runOnUiThread {
                    Toast.makeText(context, "需要存储权限才能保存图片", Toast.LENGTH_SHORT).show()
                }
                return
            }

            val picturesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
            val nebulaDir = File(picturesDir, "NebulaLock")
            if (!nebulaDir.exists()) nebulaDir.mkdirs()
            val file = File(nebulaDir, imageFileName)
            FileOutputStream(file).use { out ->
                out.write(imageBytes)
            }
            context.sendBroadcast(Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, Uri.fromFile(file)))
            (context as? Activity)?.runOnUiThread {
                Toast.makeText(context, "已保存到 $file", Toast.LENGTH_LONG).show()
            }
            return
        }

        (context as? Activity)?.runOnUiThread {
            Toast.makeText(context, "保存失败", Toast.LENGTH_SHORT).show()
        }
    } catch (e: Exception) {
        e.printStackTrace()
        (context as? Activity)?.runOnUiThread {
            Toast.makeText(context, "保存失败: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
}

/**
 * 保存文件到下载目录
 */
private fun saveFileToDownloads(context: Context, fileBytes: ByteArray, fileName: String) {
    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "*/*")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/NebulaLock")
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
            uri?.let {
                resolver.openOutputStream(it)?.use { out ->
                    out.write(fileBytes)
                }
                (context as? Activity)?.runOnUiThread {
                    Toast.makeText(context, "已保存到 下载/NebulaLock/$fileName", Toast.LENGTH_LONG).show()
                }
                return
            }
        } else {
            // 适配Android Q以下版本
            if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
                (context as? Activity)?.runOnUiThread {
                    Toast.makeText(context, "需要存储权限才能保存文件", Toast.LENGTH_SHORT).show()
                }
                return
            }

            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val nebulaDir = File(downloadsDir, "NebulaLock")
            if (!nebulaDir.exists()) nebulaDir.mkdirs()
            val file = File(nebulaDir, fileName)
            FileOutputStream(file).use { out ->
                out.write(fileBytes)
            }
            context.sendBroadcast(Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, Uri.fromFile(file)))
            (context as? Activity)?.runOnUiThread {
                Toast.makeText(context, "已保存到 下载/NebulaLock/$fileName", Toast.LENGTH_LONG).show()
            }
            return
        }
        (context as? Activity)?.runOnUiThread {
            Toast.makeText(context, "保存失败", Toast.LENGTH_SHORT).show()
        }
    } catch (e: Exception) {
        e.printStackTrace()
        (context as? Activity)?.runOnUiThread {
            Toast.makeText(context, "保存失败: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
}

/**
 * 分享文件
 */
private fun shareFile(context: Context, fileBytes: ByteArray, fileName: String, mimeType: String?) {
    try {
        // 创建临时文件
        val cacheFile = File(context.cacheDir, fileName)
        FileOutputStream(cacheFile).use { it.write(fileBytes) }

        // 获取FileProvider URI
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", cacheFile)

        // 构建分享Intent
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType ?: "*/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享文件"))
    } catch (e: Exception) {
        e.printStackTrace()
        Toast.makeText(context, "分享失败: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}

/**
 * 计算图片采样率，避免OOM
 */
private fun calculateInSampleSize(options: BitmapFactory.Options, reqWidth: Int, reqHeight: Int): Int {
    val height = options.outHeight
    val width = options.outWidth
    var inSampleSize = 1

    if (height > reqHeight || width > reqWidth) {
        val halfHeight = height / 2
        val halfWidth = width / 2

        while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
            inSampleSize *= 2
        }
    }
    return inSampleSize
}