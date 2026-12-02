package com.satpro.editor.viewmodel

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.satpro.editor.model.*
import com.satpro.editor.parser.BinFileParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ChannelFilter { ALL, TV, RADIO, FAVORITES, HD }

class SatProViewModel : ViewModel() {

    var database by mutableStateOf<ReceiverDatabase?>(null)
        private set

    var isLoading by mutableStateOf(false)
        private set

    var errorMessage by mutableStateOf<String?>(null)
        private set

    var toastMessage by mutableStateOf<String?>(null)
        private set

    var searchQuery by mutableStateOf("")
    var activeFilter by mutableStateOf(ChannelFilter.ALL)
    var selectedSatelliteIndex by mutableStateOf<Int?>(null)
    var isDarkTheme by mutableStateOf(true)

    private val undoStack = ArrayDeque<ReceiverDatabase>()
    private val redoStack = ArrayDeque<ReceiverDatabase>()
    private val maxHistory = 50

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun toggleTheme() {
        isDarkTheme = !isDarkTheme
    }

    fun clearToast() {
        toastMessage = null
    }

    fun loadBinFromUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            isLoading = true
            errorMessage = null
            try {
                val (name, bytes) = withContext(Dispatchers.IO) {
                    val resolver = context.contentResolver
                    var resolvedName = "channels.bin"
                    resolver.query(uri, null, null, null, null)?.use { cursor ->
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (cursor.moveToFirst() && nameIdx >= 0) {
                            resolvedName = cursor.getString(nameIdx) ?: resolvedName
                        }
                    }
                    val data = resolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("تعذر فتح الملف المختار.")
                    resolvedName to data
                }
                val parsed = withContext(Dispatchers.Default) {
                    BinFileParser.parse(name, bytes)
                }
                undoStack.clear()
                redoStack.clear()
                database = parsed
                toastMessage = "تم تحميل ${parsed.services.size} قناة بنجاح"
            } catch (e: Exception) {
                errorMessage = e.message ?: "حدث خطأ غير متوقع أثناء قراءة الملف."
            } finally {
                isLoading = false
            }
        }
    }

    fun loadSampleDatabase() {
        undoStack.clear()
        redoStack.clear()
        database = ReceiverDatabase(
            fileName = "nilesat_hotbird_sample.bin",
            formatTag = "SatPro Binary v1",
            rawHeader = byteArrayOf(0x53, 0x41, 0x54, 0x50),
            satellites = listOf(
                Satellite(0, "Nilesat 7.0W", "7.0W"),
                Satellite(1, "Badr 26.0E", "26.0E"),
                Satellite(2, "Hotbird 13.0E", "13.0E")
            ),
            transponders = listOf(
                Transponder(0, 0, 11747, 27500, Polarity.V),
                Transponder(1, 0, 12341, 27500, Polarity.H),
                Transponder(2, 1, 12182, 27500, Polarity.H),
                Transponder(3, 2, 11411, 27500, Polarity.H)
            ),
            services = listOf(
                ChannelService(0, 1, "الجزيرة الإخبارية HD", 0, 0, 101, ServiceType.TV, isHd = true, isFavorite = true),
                ChannelService(1, 2, "العربية HD", 0, 0, 102, ServiceType.TV, isHd = true),
                ChannelService(2, 3, "SSC 1 HD", 1, 2, 201, ServiceType.TV, isHd = true, isScrambled = true, isFavorite = true),
                ChannelService(3, 4, "MBC 1 HD", 0, 1, 104, ServiceType.TV, isHd = true),
                ChannelService(4, 5, "إذاعة القرآن الكريم", 0, 0, 105, ServiceType.RADIO),
                ChannelService(5, 6, "beIN SPORTS 1 HD", 0, 1, 106, ServiceType.TV, isHd = true, isScrambled = true, isFavorite = true),
                ChannelService(6, 7, "Rai 1 HD", 2, 3, 301, ServiceType.TV, isHd = true)
            )
        )
        toastMessage = "تم تحميل ملف القنوات التجريبي"
    }

    fun filteredChannels(): List<ChannelService> {
        val db = database ?: return emptyList()
        return db.services.filter { ch ->
            val matchesQuery = searchQuery.isBlank() ||
                ch.name.contains(searchQuery, ignoreCase = true) ||
                ch.lcn.toString() == searchQuery.trim()
            val matchesSat = selectedSatelliteIndex == null || ch.satelliteIndex == selectedSatelliteIndex
            val matchesFilter = when (activeFilter) {
                ChannelFilter.ALL -> true
                ChannelFilter.TV -> ch.serviceType == ServiceType.TV
                ChannelFilter.RADIO -> ch.serviceType == ServiceType.RADIO
                ChannelFilter.FAVORITES -> ch.isFavorite
                ChannelFilter.HD -> ch.isHd
            }
            matchesQuery && matchesSat && matchesFilter
        }
    }

    private fun commitMutation(transform: (ReceiverDatabase) -> ReceiverDatabase) {
        val current = database ?: return
        if (undoStack.size >= maxHistory) undoStack.removeFirst()
        undoStack.addLast(current)
        redoStack.clear()
        database = transform(current)
    }

    fun renameChannel(index: Int, newName: String) {
        val clean = newName.trim().take(39)
        if (clean.isEmpty()) return
        commitMutation { db ->
            db.copy(services = db.services.map { if (it.index == index) it.copy(name = clean) else it })
        }
    }

    fun toggleFavorite(index: Int) {
        commitMutation { db ->
            db.copy(services = db.services.map { if (it.index == index) it.copy(isFavorite = !it.isFavorite) else it })
        }
    }

    fun toggleLock(index: Int) {
        commitMutation { db ->
            db.copy(services = db.services.map { if (it.index == index) it.copy(isLocked = !it.isLocked) else it })
        }
    }

    fun deleteChannel(index: Int) {
        commitMutation { db ->
            val updated = db.services.filterNot { it.index == index }
                .mapIndexed { idx, item -> item.copy(lcn = idx + 1) }
            db.copy(services = updated)
        }
    }

    fun sortChannelsBySatellite() {
        commitMutation { db ->
            val sorted = db.services.sortedWith(compareBy({ it.satelliteIndex }, { it.lcn }))
                .mapIndexed { idx, item -> item.copy(lcn = idx + 1) }
            db.copy(services = sorted)
        }
        toastMessage = "تم ترتيب القنوات حسب الأقمار الصناعية"
    }

    fun cleanupEmptyTransponders() {
        val current = database ?: return
        val usedTpIds = current.services.map { it.transponderIndex }.toSet()
        val removed = current.transponders.count { it.index !in usedTpIds }
        if (removed == 0) {
            toastMessage = "لا توجد ترددات فارغة للتنظيف"
            return
        }
        commitMutation { db ->
            db.copy(transponders = db.transponders.filter { it.index in usedTpIds })
        }
        toastMessage = "تم حذف $removed تردد فارغ بنجاح"
    }

    fun removeDuplicateChannels() {
        val current = database ?: return
        val seen = HashSet<String>()
        val unique = current.services.filter { ch ->
            val key = "${ch.satelliteIndex}:${ch.name.trim().lowercase()}"
            seen.add(key)
        }.mapIndexed { idx, item -> item.copy(lcn = idx + 1) }

        val removed = current.services.size - unique.size
        if (removed == 0) {
            toastMessage = "لا توجد قنوات مكررة"
            return
        }
        commitMutation { db -> db.copy(services = unique) }
        toastMessage = "تمت إزالة $removed قناة مكررة بنجاح"
    }

    fun beautifyChannelNames() {
        commitMutation { db ->
            val cleaned = db.services.map { ch ->
                val normalized = ch.name
                    .replace(Regex("\\s+"), " ")
                    .replace(Regex("[*_~]+"), "")
                    .trim()
                ch.copy(name = normalized.ifEmpty { ch.name })
            }
            db.copy(services = cleaned)
        }
        toastMessage = "تم تنظيف وتنسيق أسماء القنوات"
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        database?.let { redoStack.addLast(it) }
        database = prev
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        database?.let { undoStack.addLast(it) }
        database = next
    }

    fun closeWorkspace() {
        database = null
        undoStack.clear()
        redoStack.clear()
        errorMessage = null
    }

    fun exportToUri(context: Context, uri: Uri) {
        val db = database ?: return
        viewModelScope.launch {
            try {
                val bytes = withContext(Dispatchers.Default) { BinFileParser.export(db) }
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                }
                toastMessage = "تم تصدير ملف القنوات بنجاح"
            } catch (e: Exception) {
                toastMessage = "فشل التصدير: ${e.message}"
            }
        }
    }
}
