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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Save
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

// 导入项目中已存在的正式类
import com.xywz.nebulalock.BaseActivity
import com.xywz.nebulalock.ImageInfo
import com.xywz.nebulalock.CryptoHelper
import com.xywz.nebulalock.VaultFileHelper

private val PageBg = Color(0xFF0B1020)
private val CardBg = Color(0xFF151C31)
private val TitleColor = Color(0xFFF5F7FF)
private val BodyColor = Color(0xFF9EA7C3)
private val Accent = Color(0xFF7C8CFF)

class VaultContentActivity : BaseActivity() {

    private lateinit var filePath: String
    private lateinit var masterKey: ByteArray
    private var contentIv: ByteArray = ByteArray(0)
    private lateinit var photoUri: Uri

    // 相机权限请求 Launcher（直接初始化，不在 lazy 中）
    private val cameraPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
        if (isGranted) {
            takePhoto() // 权限通过后直接触发拍照
        } else {
            Toast.makeText(this, "相机权限被拒绝，无法拍照", Toast.LENGTH_SHORT).show()
        }
    }

    // 拍照 Launcher（直接初始化，不在 lazy 中）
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

        // 读取现有内容（文本 + 图片列表）
        val (initialContent, initialIv, initialImages) = try {
            val file = File(filePath)
            if (!file.exists()) {
                Triple("", ByteArray(0), emptyList<ImageInfo>())
            } else {
                val json = JSONObject(file.readText())
                val contentIvBase64 = json.optString("encryptedContentIv", "")
                val encryptedContentBase64 = json.optString("encryptedContent", "")

                val (content, iv) = if (contentIvBase64.isNotBlank() && encryptedContentBase64.isNotBlank()) {
                    val ivBytes = CryptoHelper.fromBase64(contentIvBase64)
                    val encryptedBytes = CryptoHelper.fromBase64(encryptedContentBase64)
                    val decryptedBytes = CryptoHelper.decryptAesGcm(encryptedBytes, masterKey, ivBytes)
                    Pair(String(decryptedBytes), ivBytes)
                } else {
                    Pair("", ByteArray(0))
                }

                // 解析图片列表
                val images = mutableListOf<ImageInfo>()
                val imagesArray = json.optJSONArray("images")
                if (imagesArray != null && imagesArray.length() > 0) {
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
                Triple(content, iv, images)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            Triple("", ByteArray(0), emptyList<ImageInfo>())
        }

        contentIv = initialIv

        setContent {
            NebulaLockTheme {
                VaultContentScreen(
                    initialContent = initialContent,
                    initialImages = initialImages,
                    masterKey = masterKey,
                    filePath = filePath,
                    onSave = { newContent, newImages ->
                        saveContent(newContent, newImages)
                    },
                    onTakePhoto = { takePhoto() }
                )
            }
        }
    }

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

    // 图片添加回调（通知 Composable 更新列表）
    var onImageAdded: ((ImageInfo) -> Unit)? = null

    // 保存保险箱内容
    private fun saveContent(newContent: String, images: List<ImageInfo>) {
        try {
            val newIv = CryptoHelper.generateIv()
            val encrypted = CryptoHelper.encryptAesGcm(newContent.toByteArray(), masterKey, newIv)
            val success = VaultFileHelper.updateVaultContent(filePath, encrypted, newIv, images)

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

// ========== Composable 组件 ==========
@Composable
fun VaultContentScreen(
    initialContent: String,
    initialImages: List<ImageInfo>,
    masterKey: ByteArray,
    filePath: String,
    onSave: (String, List<ImageInfo>) -> Unit,
    onTakePhoto: () -> Unit
) {
    val context = LocalContext.current
    var text by remember { mutableStateOf(initialContent) }
    var images by remember { mutableStateOf(initialImages) }
    val scope = rememberCoroutineScope()
    var previewImageInfo by remember { mutableStateOf<ImageInfo?>(null) }

    LaunchedEffect(Unit) {
        (context as? VaultContentActivity)?.onImageAdded = { imageInfo ->
            images = images + imageInfo
        }
    }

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PageBg)
            .statusBarsPadding()
            .padding(16.dp)
    ) {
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
                Text("相册")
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
        }

        Spacer(Modifier.height(8.dp))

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
                if (text.isEmpty()) {
                    Text("在此输入内容...", color = BodyColor)
                }
                innerTextField()
            }
        )

        Button(
            onClick = { onSave(text, images) },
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
}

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
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = "图片缩略图",
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { onClick() },
                contentScale = androidx.compose.ui.layout.ContentScale.Crop
            )
        } else if (!isLoading) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text("图片加载失败", color = BodyColor, fontSize = MaterialTheme.typography.labelSmall.fontSize)
            }
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = Accent, modifier = Modifier.size(24.dp))
            }
        }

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

    // 缩放状态
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val transformableState = rememberTransformableState { zoomChange, panChange, rotationChange ->
        scale = (scale * zoomChange).coerceIn(1f, 8f) // 限制缩放范围 1-8 倍
        val newOffsetX = (offset.x + panChange.x * scale).coerceIn(-500f, 500f)
        val newOffsetY = (offset.y + panChange.y * scale).coerceIn(-500f, 500f)
        offset = Offset(newOffsetX, newOffsetY)
    }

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