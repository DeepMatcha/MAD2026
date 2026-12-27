package org.deepmatcha.mad.backend.school

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.Writer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.DocumentSection

internal const val MAX_PDF_BYTES = 24L * 1024 * 1024
private const val MAX_PDF_PAGES = 240
private const val MAX_TEXT_CHARS = 320_000
private val pdfSlot = Semaphore(1)
private class DocumentLimit : IOException()

/** Extract selectable text locally and retain printed page positions, including gaps from blank pages. */
suspend fun readPdfDocument(context: Context, open: () -> InputStream?): ApiResult<List<DocumentSection>> =
    withContext(Dispatchers.IO) {
        pdfSlot.withPermit {
            var temporary: File? = null
            try {
                val input = open() ?: return@withPermit pdfError("pdf_access")
                val file = input.use { source ->
                    val target = File.createTempFile("school-pdf-", ".tmp", context.cacheDir)
                    temporary = target
                    target.outputStream().use { out ->
                        val buffer = ByteArray(32768)
                        var size = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = source.read(buffer)
                            if (count < 0) break
                            size += count
                            if (size > MAX_PDF_BYTES) throw DocumentLimit()
                            out.write(buffer, 0, count)
                        }
                    }
                    target
                }
                val signature = file.inputStream().use { inputStream ->
                    val head = ByteArray(1024)
                    val count = inputStream.read(head)
                    count > 0 && String(head, 0, count, Charsets.ISO_8859_1).contains("%PDF-")
                }
                if (!signature) return@withPermit pdfError("pdf_invalid")
                PDFBoxResourceLoader.init(context.applicationContext)
                val memory = MemoryUsageSetting.setupMixed(8L shl 20, 96L shl 20).setTempDir(context.cacheDir)
                PDDocument.load(file, memory).use { pdf ->
                    if (pdf.isEncrypted) return@withPermit pdfError("pdf_encrypted")
                    if (pdf.numberOfPages > MAX_PDF_PAGES) throw DocumentLimit()
                    val pageText = StringBuilder()
                    var total = 0
                    val sections = mutableListOf<DocumentSection>()
                    val job = currentCoroutineContext()
                    val writer = object : Writer() {
                        override fun write(cbuf: CharArray, off: Int, len: Int) {
                            job.ensureActive()
                            total += len
                            if (total > MAX_TEXT_CHARS) throw DocumentLimit()
                            pageText.append(cbuf, off, len)
                        }
                        override fun close() = Unit
                        override fun flush() = Unit
                    }
                    val stripper = object : PDFTextStripper() {
                        override fun startPage(page: PDPage) {
                            job.ensureActive()
                            pageText.setLength(0)
                            super.startPage(page)
                        }
                        override fun endPage(page: PDPage) {
                            super.endPage(page)
                            val text = pageText.toString().trim()
                            if (text.isNotEmpty()) sections += DocumentSection(currentPageNo, text)
                        }
                    }
                    stripper.sortByPosition = true
                    stripper.writeText(pdf, writer)
                    if (sections.isEmpty()) pdfError("pdf_no_text") else ApiResult.Success(sections)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: DocumentLimit) {
                pdfError("document_too_large")
            } catch (_: InvalidPasswordException) {
                pdfError("pdf_encrypted")
            } catch (_: SecurityException) {
                pdfError("pdf_access")
            } catch (_: Exception) {
                pdfError("pdf_invalid")
            } finally {
                temporary?.delete()
            }
        }
    }

internal fun pdfError(detail: String) = ApiResult.Failure(when (detail) {
    "pdf_access" -> ApiErrorCode.FORBIDDEN
    "pdf_invalid" -> ApiErrorCode.PARSE_FAILED
    else -> ApiErrorCode.UNSUPPORTED
}, false, detail)
