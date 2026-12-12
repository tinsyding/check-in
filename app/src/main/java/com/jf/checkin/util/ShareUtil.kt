package com.jf.checkin.util

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

object ShareUtil {

    /**
     * 调起安卓原生的“发送给”弹窗（ShareSheet）
     * 支持直接发送到微信好友、企业微信群、QQ、邮件或保存到系统相册/文件
     */
    fun shareImage(context: Context, imageFile: File, title: String = "发送签到表") {
        val authority = "${context.packageName}.fileprovider"
        val contentUri = FileProvider.getUriForFile(context, authority, imageFile)

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, contentUri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val chooserIntent = Intent.createChooser(shareIntent, "发送签到表给...")
        chooserIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooserIntent)
    }

    /**
     * 分享图片压缩包。ClipData 用于兼容部分只读取 ClipData 的接收方。
     */
    fun shareZip(context: Context, zipFile: File, title: String = "分享图片压缩包") {
        val authority = "${context.packageName}.fileprovider"
        val contentUri = FileProvider.getUriForFile(context, authority, zipFile)

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, contentUri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            clipData = android.content.ClipData.newRawUri("zip", contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val chooserIntent = Intent.createChooser(shareIntent, "分享图片压缩包给...")
        chooserIntent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
        )
        context.startActivity(chooserIntent)
    }

    /**
     * 调起安卓原生的“发送给”分享 PDF 文件（可直接发至微信、QQ 或无线打印机）
     */
    fun sharePdf(
        context: Context,
        pdfFile: File,
        title: String = "发送席卡 PDF",
        chooserTitle: String = "发送 PDF 给..."
    ) {
        val authority = "${context.packageName}.fileprovider"
        val contentUri = FileProvider.getUriForFile(context, authority, pdfFile)

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, contentUri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            clipData = android.content.ClipData.newRawUri("pdf", contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val chooserIntent = Intent.createChooser(shareIntent, chooserTitle)
        chooserIntent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
        )
        context.startActivity(chooserIntent)
    }

    /**
     * 分享单个或多个 PDF 文件（兼容单文件 ACTION_SEND 与多文件 ACTION_SEND_MULTIPLE）。
     */
    fun sharePdfs(
        context: Context,
        pdfFiles: List<File>,
        chooserTitle: String = "分享 PDF"
    ) {
        if (pdfFiles.isEmpty()) return
        if (pdfFiles.size == 1) {
            sharePdf(context, pdfFiles[0], title = pdfFiles[0].name, chooserTitle = chooserTitle)
            return
        }
        val authority = "${context.packageName}.fileprovider"
        val uris = ArrayList(pdfFiles.map { FileProvider.getUriForFile(context, authority, it) })
        val clip = android.content.ClipData.newRawUri("pdf", uris[0]).apply {
            for (i in 1 until uris.size) {
                addItem(android.content.ClipData.Item(uris[i]))
            }
        }
        val shareIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "application/pdf"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            clipData = clip
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooserIntent = Intent.createChooser(shareIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(chooserIntent)
        } catch (_: android.content.ActivityNotFoundException) {
            android.widget.Toast.makeText(context, "未找到可分享 PDF 的应用", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    /**
     * 分享任意类型的本地文件（通过 FileProvider 授权）。
     */
    fun shareFile(
        context: Context,
        file: File,
        mimeType: String,
        title: String = file.name,
        chooserTitle: String = "分享文件"
    ) {
        val authority = "${context.packageName}.fileprovider"
        val contentUri = FileProvider.getUriForFile(context, authority, file)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType.ifBlank { "*/*" }
            putExtra(Intent.EXTRA_STREAM, contentUri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            clipData = android.content.ClipData.newRawUri("file", contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooserIntent = Intent.createChooser(shareIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(chooserIntent)
        } catch (_: android.content.ActivityNotFoundException) {
            android.widget.Toast.makeText(context, "未找到可分享该文件的应用", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    /**
     * 调用系统默认应用打开/预览本地文件（如导出后的微课 MP4 视频）。
     */
    fun openFile(
        context: Context,
        file: File,
        mimeType: String,
        chooserTitle: String = "选择打开方式"
    ) {
        val authority = "${context.packageName}.fileprovider"
        val contentUri = FileProvider.getUriForFile(context, authority, file)
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, mimeType.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(viewIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(chooser)
        } catch (_: android.content.ActivityNotFoundException) {
            android.widget.Toast.makeText(context, "未找到可打开该文件的应用", android.widget.Toast.LENGTH_LONG).show()
        }
    }
}
