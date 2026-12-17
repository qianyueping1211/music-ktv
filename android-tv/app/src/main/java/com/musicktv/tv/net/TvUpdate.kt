package com.musicktv.tv.net

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.InetSocketAddress
import java.net.Proxy
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

internal class TvUpdate(serverUrl: String) {
    private val repo = "https://github.com/qianyueping1211/music-ktv/releases"
    private val client = OkHttpClient.Builder()
        .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved(serverUrl.toHttpUrl().host, 7890)))
        .followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(3, TimeUnit.MINUTES)
        .build()

    fun latest(): String {
        val request = Request.Builder().url("$repo/latest").head().build()
        client.newBuilder().followRedirects(false).build().newCall(request).execute().use { response ->
            val location = response.header("Location").orEmpty()
            require(response.isRedirect && location.startsWith("$repo/tag/v")) { "未能获取 GitHub 正式版" }
            return location.removePrefix("$repo/tag/v").also { versionParts(it) }
        }
    }

    @Suppress("DEPRECATION")
    fun download(context: Context, version: String): File {
        versionParts(version)
        val name = "music-ktv-tv-v$version.apk"
        val url = "$repo/download/v$version/$name"
        val digest = client.newCall(Request.Builder().url("$url.sha256").build()).execute().use {
            check(it.isSuccessful) { "发布包校验文件尚未就绪" }
            it.peekBody(256).string().trim().substringBefore(' ').lowercase()
        }
        check(digest.matches(Regex("[a-f0-9]{64}"))) { "校验文件格式错误" }
        val folder = File(context.cacheDir, "updates").apply { mkdirs() }
        val file = File.createTempFile("ktv-", ".apk", folder)
        try {
            val hash = MessageDigest.getInstance("SHA-256")
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                check(response.isSuccessful) { "下载失败，GitHub 返回 ${response.code}" }
                val stream = checkNotNull(response.body).byteStream()
                file.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    var size = 0L
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        size += count
                        check(size <= 150L * 1024 * 1024) { "安装包过大" }
                        hash.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                }
            }
            check(hash.digest().joinToString("") { "%02x".format(it) } == digest) { "下载校验失败" }
            val manager = context.packageManager
            val installed = manager.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
            val next = checkNotNull(manager.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNATURES)) { "无法解析安装包" }
            check(next.packageName == context.packageName && next.versionName == version) { "应用包名或版本不符" }
            check(!next.signatures.isNullOrEmpty() && installed.signatures?.toSet() == next.signatures?.toSet()) {
                "新版与当前版签名不同，无法覆盖安装。已保留当前版本和数据。"
            }
            val higher = if (Build.VERSION.SDK_INT >= 28) next.longVersionCode > installed.longVersionCode
                else next.versionCode > installed.versionCode
            check(higher) { "版本编号未提升，已停止安装" }
            return file
        } catch (failure: Exception) {
            file.delete()
            throw failure
        }
    }

    fun cancel() = client.dispatcher.cancelAll()

    companion object {
        private fun versionParts(value: String): List<Int> {
            require(value.matches(Regex("[0-9]{1,8}([.][0-9]{1,8}){2}"))) { "无法识别正式版本号" }
            return value.split('.').map { it.toInt() }
        }

        fun newer(latest: String, installed: String): Boolean {
            val next = versionParts(latest)
            val current = versionParts(installed.substringBefore('-'))
            for (index in next.indices) if (next[index] != current[index]) return next[index] > current[index]
            return false
        }
    }
}
