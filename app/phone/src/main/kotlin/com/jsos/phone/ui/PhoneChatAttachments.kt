package com.jsos.phone.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.jsos.phone.core.AttachmentOwner
import com.jsos.phone.data.currentCoordinates
import java.io.File
import java.io.InputStream
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PhoneChatAttachments(
    val camera: () -> Unit,
    val gallery: () -> Unit,
    val textFile: () -> Unit,
    val location: () -> Unit,
)

/** Registered for the whole Core composition, so closing the Plus menu keeps results registered. */
@Composable
fun rememberPhoneChatAttachments(chat: ChatViewModel): PhoneChatAttachments {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pending = rememberSaveable { Bundle() }
    fun notice(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    fun begin(kind: String): AttachmentOwner? {
        val owner = chat.attachmentOwner()
        if (owner == null) notice("Öffne zuerst eine verbundene Chatsitzung.")
        else pending.putStringArrayList(kind, arrayListOf(owner.gateway, owner.session))
        return owner
    }
    fun consume(kind: String): AttachmentOwner? {
        val saved = pending.getStringArrayList(kind)
        pending.remove(kind)
        return saved?.takeIf { it.size == 2 }?.let { AttachmentOwner(it[0], it[1]) }
    }
    fun valid(owner: AttachmentOwner?) = owner != null && owner == chat.attachmentOwner()
    fun attempt(action: () -> Unit) {
        try { action() } catch (_: Exception) { notice("Diese Auswahl ist auf dem Handy nicht verfügbar.") }
    }
    fun process(owner: AttachmentOwner?, image: Boolean, stream: () -> InputStream?, cleanup: () -> Unit = {}) {
        if (owner == null || !valid(owner)) { cleanup(); return }
        scope.launch {
            try {
                if (image) {
                    val photo = withContext(Dispatchers.IO) {
                        PhoneAttachmentContent.readPhoto(requireNotNull(stream()))
                    }
                    if (valid(owner) && !chat.stagePhonePhoto(owner, photo)) notice("Es warten bereits vier Fotos.")
                } else {
                    val value = withContext(Dispatchers.IO) {
                        PhoneAttachmentContent.readText(requireNotNull(stream()))
                    }
                    chat.insertAttachmentText(owner, value)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (valid(owner)) notice(if (image) "Bild nicht lesbar oder größer als 16 MiB." else "UTF-8-Textdatei bis 64 KiB auswählen.")
            } finally { cleanup() }
        }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        val owner = consume("gallery")
        if (uri != null) process(owner, true, { context.contentResolver.openInputStream(uri) })
    }
    val text = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val owner = consume("text")
        if (uri != null) process(owner, false, { context.contentResolver.openInputStream(uri) })
    }
    val cameraDir = File(context.cacheDir, "chat-camera")
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success: Boolean ->
        val owner = consume("camera")
        val name = pending.getString("cameraFile")
        pending.remove("cameraFile")
        if (name != null && name.matches(Regex("capture-[a-zA-Z0-9-]+[.]jpg"))) {
            val file = File(cameraDir, name)
            if (success) process(owner, true, { file.inputStream() }, { file.delete() }) else file.delete()
        }
    }
    fun launchCamera() {
        val owner = pending.getStringArrayList("camera") ?: return
        if (owner != arrayListOf(chat.attachmentOwner()?.gateway, chat.attachmentOwner()?.session)) return
        cameraDir.mkdirs()
        val file = File.createTempFile("capture-", ".jpg", cameraDir)
        try {
            pending.putString("cameraFile", file.name)
            take.launch(FileProvider.getUriForFile(context, "${context.packageName}.chatcamera", file))
        } catch (failure: Exception) {
            pending.remove("cameraFile"); pending.remove("camera"); file.delete()
            throw failure
        }
    }
    val cameraGrant = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) attempt(::launchCamera) else { consume("camera"); notice("Kamerazugriff wurde nicht freigegeben.") }
    }
    fun locate() {
        val owner = consume("location") ?: return
        if (!valid(owner)) return
        scope.launch {
            val pos = try { currentCoordinates(context) } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { null }
            if (!valid(owner)) return@launch
            if (pos == null) notice("Aktuell ist kein Standort verfügbar.")
            else chat.insertAttachmentText(owner, String.format(Locale.ROOT, "Standort: %.5f, %.5f", pos.latitude, pos.longitude))
        }
    }
    val coarseGrant = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) locate() else { consume("location"); notice("Standort wurde nicht freigegeben.") }
    }
    return PhoneChatAttachments(
        camera = {
            if (begin("camera") != null) attempt {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) launchCamera()
                else cameraGrant.launch(Manifest.permission.CAMERA)
            }
        },
        gallery = { if (begin("gallery") != null) attempt { gallery.launch("image/*") } },
        textFile = { if (begin("text") != null) attempt { text.launch(arrayOf("text/*", "application/json", "application/xml")) } },
        location = {
            if (begin("location") != null) attempt {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) locate()
                else coarseGrant.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
        },
    )
}
