package ru.moyasistema.app

import android.Manifest
import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.platform.LocalContext
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val Context.dataStore by preferencesDataStore(name = "moya_sistema")
private val STATE = stringPreferencesKey("state_v2")
private val LEGACY_STATE = stringPreferencesKey("state_v1")

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MoyaApp() }
    }
}

private data class Task(val title: String, val done: Boolean = false)
private data class Note(val id: Long, val text: String, val imagePath: String = "", val audioPath: String = "", val date: String)
private val sections = listOf("Сегодня", "Форма", "Развитие", "Карьера", "Финансы", "Заметки")

@Composable
fun MoyaApp() {
    val context = LocalContext.current
    val activity = context as ComponentActivity
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf("Сегодня") }
    var tasks by remember { mutableStateOf(listOf(
        Task("Поесть по плану"), Task("Выполнить тренировку или восстановиться"),
        Task("Прочитать 10 страниц"), Task("Практика общения / речи"), Task("Записать итоги дня")
    )) }
    var notes by remember { mutableStateOf(listOf<Note>()) }
    var oldNotes by remember { mutableStateOf("") }
    var weight by remember { mutableStateOf("64") }
    var newTask by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }
    var selectedImage by remember { mutableStateOf("") }
    var isRecording by remember { mutableStateOf(false) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var recordingPath by remember { mutableStateOf("") }
    var playingId by remember { mutableStateOf<Long?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }

    fun persist() {
        val root = JSONObject()
        val taskArray = JSONArray()
        tasks.forEach { taskArray.put(JSONObject().put("title", it.title).put("done", it.done)) }
        val noteArray = JSONArray()
        notes.forEach { noteArray.put(JSONObject().put("id", it.id).put("text", it.text).put("image", it.imagePath).put("audio", it.audioPath).put("date", it.date)) }
        root.put("tasks", taskArray).put("notesList", noteArray).put("notes", oldNotes).put("weight", weight)
        scope.launch { context.dataStore.edit { it[STATE] = root.toString() } }
    }

    LaunchedEffect(Unit) {
        context.dataStore.data.collect { prefs ->
            val raw = prefs[STATE] ?: prefs[LEGACY_STATE] ?: return@collect
            try {
                val root = JSONObject(raw)
                val taskArray = root.optJSONArray("tasks") ?: JSONArray()
                if (taskArray.length() > 0) tasks = (0 until taskArray.length()).map { i ->
                    val t = taskArray.getJSONObject(i); Task(t.optString("title"), t.optBoolean("done"))
                }
                oldNotes = root.optString("notes", "")
                weight = root.optString("weight", "64")
                val noteArray = root.optJSONArray("notesList") ?: JSONArray()
                notes = (0 until noteArray.length()).map { i ->
                    val n = noteArray.getJSONObject(i)
                    Note(n.optLong("id"), n.optString("text"), n.optString("image"), n.optString("audio"), n.optString("date"))
                }
                if (notes.isEmpty() && oldNotes.isNotBlank()) {
                    notes = listOf(Note(System.currentTimeMillis(), oldNotes, date = "Старая заметка"))
                    oldNotes = ""
                }
            } catch (_: Exception) { }
        }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val folder = File(context.filesDir, "note_images").apply { mkdirs() }
                val target = File(folder, "image_${System.currentTimeMillis()}.jpg")
                context.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { output -> input.copyTo(output) } }
                selectedImage = target.absolutePath
            } catch (_: Exception) { }
        }
    }
    val audioPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && !isRecording) {
            try {
                val folder = File(context.filesDir, "voice_notes").apply { mkdirs() }
                val file = File(folder, "voice_${System.currentTimeMillis()}.m4a")
                val newRecorder = createMediaRecorder(context)
                newRecorder.setAudioSource(MediaRecorder.AudioSource.MIC)
                newRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                newRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                newRecorder.setOutputFile(file.absolutePath)
                newRecorder.prepare(); newRecorder.start()
                recorder = newRecorder; recordingPath = file.absolutePath; isRecording = true
            } catch (_: Exception) { isRecording = false }
        }
    }

    val bg = Color(0xFF101216); val panel = Color(0xFF1B1F26); val muted = Color(0xFF9AA4B2); val accent = Color(0xFFB7F36B)
    MaterialTheme(colorScheme = darkColorScheme(background = bg, surface = panel, primary = accent, onPrimary = Color(0xFF17200C), onBackground = Color.White, onSurface = Color.White)) {
        Scaffold(containerColor = bg, bottomBar = {
            NavigationBar(containerColor = panel) {
                val icons = listOf(Icons.Default.Today, Icons.Default.FitnessCenter, Icons.Default.Psychology, Icons.Default.Work, Icons.Default.AccountBalanceWallet, Icons.Default.EditNote)
                sections.forEachIndexed { i, section ->
                    NavigationBarItem(selected = tab == section, onClick = { tab = section }, icon = { Icon(icons[i], null) }, label = { Text(section, fontSize = 9.sp) }, colors = NavigationBarItemDefaults.colors(selectedIconColor = accent, selectedTextColor = accent, indicatorColor = Color(0xFF303A29), unselectedIconColor = muted, unselectedTextColor = muted))
                }
            }
        }) { pad ->
            Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("МОЯ СИСТЕМА", color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Text(when (tab) { "Сегодня" -> "Твой день. Твои решения."; "Форма" -> "Строим сильное тело."; "Развитие" -> "Прокачивай себя."; "Карьера" -> "Следующий уровень."; "Финансы" -> "Держи деньги под контролем."; else -> "Фиксируй важное." }, fontSize = 25.sp, fontWeight = FontWeight.Bold, lineHeight = 31.sp)
                Text(LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy")), color = muted, fontSize = 13.sp)
                when (tab) {
                    "Сегодня" -> {
                        val done = tasks.count { it.done }
                        CardBox(panel) {
                            Text("ПРОГРЕСС ДНЯ", color = muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text("$done из ${tasks.size} задач", fontSize = 23.sp, fontWeight = FontWeight.Bold)
                            LinearProgressIndicator(progress = { if (tasks.isEmpty()) 0f else done.toFloat() / tasks.size }, modifier = Modifier.fillMaxWidth().height(8.dp), color = accent, trackColor = Color(0xFF343A43))
                        }
                        Text("Главные задачи", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        tasks.forEachIndexed { i, task ->
                            Row(Modifier.fillMaxWidth().background(panel, RoundedCornerShape(14.dp)).clickable { tasks = tasks.toMutableList().also { it[i] = task.copy(done = !task.done) }; persist() }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = task.done, onCheckedChange = { value -> tasks = tasks.toMutableList().also { it[i] = task.copy(done = value) }; persist() }, colors = CheckboxDefaults.colors(checkedColor = accent, checkmarkColor = bg))
                                Text(task.title, Modifier.weight(1f), color = if (task.done) muted else Color.White)
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) { Field(newTask, { newTask = it }, "Новая задача", Modifier.weight(1f)); Button(onClick = { if (newTask.isNotBlank()) { tasks = tasks + Task(newTask.trim()); newTask = ""; persist() } }, colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = bg)) { Text("+") } }
                    }
                    "Форма" -> {
                        CardBox(panel) { Text("ТЕКУЩИЙ ВЕС", color = muted, fontSize = 11.sp); Field(weight, { weight = it.filter { c -> c.isDigit() || c == '.' || c == ',' } }, "Вес утром, кг"); Text("Цель: 70 кг · ориентир по жиру: 13–14%", color = accent) }
                        InfoCard("Тренировки", "Силовые 3 раза в неделю. Чередуй тренировки A/B, фиксируй рабочие веса и технику.")
                        InfoCard("Питание", "Ориентир из нашего плана: около 2 500–2 600 ккал и 140 г белка. Корректируй по динамике веса.")
                        InfoCard("Контроль", "Взвешивайся утром и смотри среднее за 7 дней, а не отдельные скачки.")
                        Button(onClick = { persist() }, colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = bg)) { Text("Сохранить вес") }
                    }
                    "Развитие" -> { InfoCard("Уверенность и общение", "Каждый день: один небольшой разговор, ясная формулировка мысли и короткая рефлексия."); InfoCard("Мышление", "Читай, выписывай идеи и проверяй их действиями. Цель — не мотивация, а регулярная практика."); InfoCard("Дисциплина", "Минимум на тяжёлый день: одно полезное действие на 10 минут.") }
                    "Карьера" -> { InfoCard("Маршрут", "Производство стройхимии → знание продукта и рынка → продажи / закупки / ассортимент → категорийный менеджмент."); InfoCard("Еженедельный шаг", "Изучи один продукт, конкурента, канал продаж или принцип ценообразования. Запиши практический вывод."); InfoCard("Портфолио опыта", "Фиксируй улучшения на работе, знания герметиков, стройхимии, клиентов и ассортимента.") }
                    "Финансы" -> { InfoCard("Обязательства", "Заноси ежемесячный платёж по кредитам и дату списания. Ранее ты называл сумму около 25 000 ₽ — проверь, актуальна ли она."); InfoCard("Правило", "Сначала обязательные платежи и базовые расходы, затем накопления и необязательные покупки."); InfoCard("Еженедельный обзор", "Записывай доходы, расходы и остаток. Ищи повторяющиеся лишние траты.") }
                    else -> {
                        Text("Личные заметки", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        BasicTextField(value = noteText, onValueChange = { noteText = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp).background(panel, RoundedCornerShape(16.dp)).padding(16.dp), textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 16.sp, lineHeight = 24.sp), decorationBox = { inner -> if (noteText.isEmpty()) Text("Мысли, выводы, идеи, наблюдения за собой…", color = muted); inner() })
                        if (selectedImage.isNotBlank()) {
                            AsyncImage(model = File(selectedImage), contentDescription = "Фото к заметке", modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp).background(panel, RoundedCornerShape(14.dp)))
                            TextButton(onClick = { selectedImage = "" }) { Text("Убрать фото", color = muted) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = { imagePicker.launch(arrayOf("image/*")) }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.AddPhotoAlternate, null); Spacer(Modifier.width(6.dp)); Text("Фото") }
                            OutlinedButton(onClick = {
                                if (!isRecording) audioPermission.launch(Manifest.permission.RECORD_AUDIO)
                                else {
                                    try { recorder?.stop(); recorder?.release() } catch (_: Exception) { }
                                    recorder = null; isRecording = false
                                }
                            }, modifier = Modifier.weight(1f), colors = ButtonDefaults.outlinedButtonColors(contentColor = if (isRecording) Color(0xFFFF7777) else accent)) {
                                Icon(if (isRecording) Icons.Default.Stop else Icons.Default.Mic, null); Spacer(Modifier.width(6.dp)); Text(if (isRecording) "Стоп" else "Голос")
                            }
                        }
                        if (isRecording) Text("Идёт запись голоса… Нажми «Стоп», когда закончишь.", color = Color(0xFFFF9B9B), fontSize = 13.sp)
                        Button(onClick = {
                            if (noteText.isNotBlank() || selectedImage.isNotBlank() || recordingPath.isNotBlank()) {
                                val date = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy · HH:mm"))
                                notes = listOf(Note(System.currentTimeMillis(), noteText.trim(), selectedImage, recordingPath, date)) + notes
                                noteText = ""; selectedImage = ""; recordingPath = ""; persist()
                            }
                        }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = bg)) { Text("Сохранить запись") }
                        if (notes.isNotEmpty()) Text("История записей", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        notes.forEach { note ->
                            CardBox(panel) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(note.date, color = muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                    IconButton(onClick = { notes = notes.filterNot { it.id == note.id }; if (playingId == note.id) { player?.release(); player = null; playingId = null }; persist() }) { Icon(Icons.Default.DeleteOutline, contentDescription = "Удалить заметку", tint = muted) }
                                }
                                if (note.text.isNotBlank()) Text(note.text, fontSize = 15.sp, lineHeight = 22.sp)
                                if (note.imagePath.isNotBlank() && File(note.imagePath).exists()) AsyncImage(model = File(note.imagePath), contentDescription = "Фото из заметки", modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp))
                                if (note.audioPath.isNotBlank() && File(note.audioPath).exists()) {
                                    OutlinedButton(onClick = {
                                        try {
                                            if (playingId == note.id) { player?.stop(); player?.release(); player = null; playingId = null }
                                            else {
                                                player?.release()
                                                player = MediaPlayer().apply { setDataSource(note.audioPath); setOnCompletionListener { it.release(); player = null; playingId = null }; prepare(); start() }
                                                playingId = note.id
                                            }
                                        } catch (_: Exception) { player = null; playingId = null }
                                    }) { Icon(if (playingId == note.id) Icons.Default.Stop else Icons.Default.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text(if (playingId == note.id) "Остановить" else "Прослушать голосовую заметку") }
                                }
                            }
                        }
                        if (notes.isEmpty()) Text("Здесь будут храниться твои текстовые, голосовые и фотозаметки.", color = muted, fontSize = 13.sp)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("Данные и вложения хранятся на этом устройстве.", color = muted, fontSize = 11.sp)
            }
        }
    }
}

@Composable private fun CardBox(color: Color, content: @Composable ColumnScope.() -> Unit) { Column(Modifier.fillMaxWidth().background(color, RoundedCornerShape(18.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content) }
@Composable private fun InfoCard(title: String, body: String) { CardBox(Color(0xFF1B1F26)) { Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp); Text(body, color = Color(0xFFB5BEC9), fontSize = 14.sp, lineHeight = 21.sp) } }
@Composable private fun Field(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier) { BasicTextField(value = value, onValueChange = onChange, modifier = modifier.background(Color(0xFF292F38), RoundedCornerShape(12.dp)).padding(14.dp), singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 15.sp), decorationBox = { inner -> if (value.isEmpty()) Text(hint, color = Color(0xFF9AA4B2)); inner() }) }

@Suppress("DEPRECATION")
private fun createMediaRecorder(context: Context): MediaRecorder =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()
