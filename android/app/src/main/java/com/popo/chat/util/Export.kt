package com.popo.chat.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.popo.chat.data.MessageEntity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Escape {
    /** Mirrors web escapeHtml. */
    fun html(text: String): String =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    /** Mirrors web escapeAttr. */
    fun attr(text: String): String =
        text.replace("&", "&amp;").replace("'", "&#39;").replace("\"", "&quot;")
            .replace("<", "&lt;").replace(">", "&gt;")

    fun markdown(text: String): String =
        text.replace("\\", "\\\\").replace("`", "\\`").replace("*", "\\*")
            .replace("_", "\\_").replace("#", "\\#")
}

object ChatExporter {

    fun toJson(messages: List<MessageEntity>): String {
        val arr = JSONArray()
        messages.forEach { m ->
            arr.put(
                JSONObject()
                    .put("sender", m.senderName)
                    .put("tag", m.senderTag)
                    .put("content", m.content)
                    .put("time", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US).format(Date(m.timestamp)))
                    .put("type", m.type)
            )
        }
        return arr.toString(2)
    }

    fun toHtml(conversationName: String, messages: List<MessageEntity>): String {
        val sb = StringBuilder()
        sb.append("<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"UTF-8\">")
        sb.append("<title>Popo Chat - ").append(Escape.html(conversationName)).append("</title></head><body>")
        sb.append("<h1>Chat with ").append(Escape.html(conversationName)).append("</h1>")
        messages.forEach { m ->
            val time = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(m.timestamp))
            sb.append("<p><strong>").append(Escape.html(m.senderName))
            if (m.senderTag.isNotBlank()) sb.append(" [#").append(Escape.html(m.senderTag)).append("]")
            sb.append("</strong> <small>").append(time).append("</small><br>")
            sb.append(Escape.html(m.content)).append("</p>")
        }
        sb.append("</body></html>")
        return sb.toString()
    }

    fun toMarkdown(conversationName: String, messages: List<MessageEntity>): String {
        val sb = StringBuilder()
        sb.append("# Chat with ").append(conversationName).append("\n\n")
        messages.forEach { m ->
            val time = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(m.timestamp))
            sb.append("**").append(Escape.markdown(m.senderName))
            if (m.senderTag.isNotBlank()) sb.append("** #").append(m.senderTag) else sb.append("**")
            sb.append("  \n").append(Escape.markdown(m.content)).append("\n\n")
        }
        return sb.toString()
    }
}

object Share {
    fun text(context: Context, subject: String, text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        // Application context requires FLAG_ACTIVITY_NEW_TASK; without it,
        // startActivity throws AndroidRuntimeException.
        val chooser = Intent.createChooser(intent, "Share $subject").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    /** Share via a temporary file (used for export downloads). */
    fun file(context: Context, filename: String, content: String, mime: String) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, filename)
        file.writeText(content)
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Export $filename").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}
