package design.youcancallmeben.robowidget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.ViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import design.youcancallmeben.robowidget.core.DeviceInfo
import design.youcancallmeben.robowidget.core.Labels
import design.youcancallmeben.robowidget.core.RoutineEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val model = ViewModelProvider(this)[RoboViewModel::class.java]
        setContent { RobotTheme { RoboScreen(model) } }
    }

    override fun onResume() {
        super.onResume()
        ViewModelProvider(this)[RoboViewModel::class.java].reloadSession()
        lifecycleScope.launch { RoboWidget().updateAll(this@MainActivity) }
    }
}

class RoboViewModel(private val savedState: SavedStateHandle) : ViewModel() {
    private var savedEmail by mutableStateOf(savedState.get<String>("email").orEmpty())
    var email: String
        get() = savedEmail
        set(value) {
            savedEmail = value
            savedState["email"] = value
        }
    var code by mutableStateOf("")
    private var savedCodeStep by mutableStateOf(savedState.get<Boolean>("codeRequested") ?: false)
    var codeRequested: Boolean
        get() = savedCodeStep
        private set(value) {
            savedCodeStep = value
            savedState["codeRequested"] = value
        }
    var busy by mutableStateOf(false)
        private set
    var notice by mutableStateOf("")
        private set
    var isError by mutableStateOf(false)
        private set
    var loading by mutableStateOf(true)
        private set
    var vacuum by mutableStateOf<String?>(null)
        private set
    var candidates by mutableStateOf<List<DeviceInfo>>(emptyList())
        private set

    init {
        viewModelScope.launch {
            Graph.secrets.sessionPresent.collect { present ->
                if (present != null) {
                    vacuum = if (present) withContext(Dispatchers.IO) { Graph.repo.session()?.deviceName } else null
                    loading = false
                }
            }
        }
    }

    fun reloadSession() {
        viewModelScope.launch {
            vacuum = withContext(Dispatchers.IO) { Graph.repo.session()?.deviceName }
            loading = false
        }
    }

    fun changeEmail() {
        codeRequested = false
        code = ""
        notice = ""
    }

    fun sendCode() = run {
        withContext(Dispatchers.IO) { Graph.repo.sendCode(email).getOrThrow() }
        codeRequested = true
    }

    fun login() = run {
        withContext(Dispatchers.IO) { Graph.repo.login(email, code).getOrThrow() }
        email = ""
        code = ""
        codeRequested = false
        vacuum = ""
        refreshAccount(null)
    }

    fun refresh(device: DeviceInfo? = null) = run { refreshAccount(device) }

    fun dismissPicker() { candidates = emptyList() }

    private suspend fun refreshAccount(device: DeviceInfo?) {
        candidates = emptyList()
        notice = withContext(Dispatchers.IO) { Graph.repo.refresh(device).getOrThrow() }
        vacuum = withContext(Dispatchers.IO) { Graph.repo.session()?.deviceName }
        RoboWidget().updateAll(Graph.context())
    }

    fun update(routine: RoutineEntry) = run {
        Graph.settings.setRoutine(routine)
        RoboWidget().updateAll(Graph.context())
    }

    fun move(routines: List<RoutineEntry>, index: Int, by: Int) = run {
        val reordered = routines.toMutableList()
        reordered.add(index + by, reordered.removeAt(index))
        Graph.settings.replaceRoutines(reordered.mapIndexed { order, routine -> routine.copy(order = order) })
        RoboWidget().updateAll(Graph.context())
    }

    fun logout() = run {
        withContext(Dispatchers.IO) { Graph.repo.logout() }
        vacuum = null
        RoboWidget().updateAll(Graph.context())
    }

    private fun run(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        notice = ""
        isError = false
        viewModelScope.launch {
            try {
                action()
            } catch (e: AppRepo.ChooseVacuum) {
                candidates = e.devices
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                isError = true
                notice = normalActionError(e)
                RoboWidget().updateAll(Graph.context())
            } finally {
                busy = false
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoboScreen(model: RoboViewModel) {
    var overflow by remember { mutableStateOf(false) }
    var logout by remember { mutableStateOf(false) }
    /** The routine being edited and the name shown for it. */
    var editing by remember { mutableStateOf<Pair<RoutineEntry, String>?>(null) }
    var pinMessage by remember { mutableStateOf("") }
    val routines by Graph.settings.routines.collectAsStateWithLifecycle(emptyList())
    val lastAction by Graph.settings.lastAction.collectAsStateWithLifecycle(null)
    val refreshNotice by Graph.settings.refreshNotice.collectAsStateWithLifecycle(null)
    val context = LocalContext.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(context.getString(R.string.app_name)) },
                actions = {
                    if (model.vacuum != null) {
                        IconButton({ overflow = true }, modifier = Modifier.semantics { contentDescription = "More options" }) {
                            RoundedMenuGlyph()
                        }
                        DropdownMenu(overflow, { overflow = false }) {
                            DropdownMenuItem(text = { Text("Log out") }, onClick = { overflow = false; logout = true })
                        }
                    }
                },
            )
        },
    ) { insets -> BoxWithConstraints(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding()) {
        val backgroundError = refreshNotice.takeIf { model.vacuum != null }
        val notice = model.notice.ifBlank { backgroundError.orEmpty() }
        val noticeIsError = model.isError || model.notice.isBlank()
        LazyColumn(
            Modifier.fillMaxSize(),
            // On a wide screen the content stays a readable column, but all of it scrolls.
            contentPadding = PaddingValues(horizontal = maxOf(24.dp, (maxWidth - MAX_CONTENT_WIDTH) / 2), vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (model.loading) {
                item { CircularProgressIndicator() }
            } else if (model.vacuum == null) {
                item { Heading("Log in", MaterialTheme.typography.headlineMedium) }
                if (!model.codeRequested) {
                    item {
                        OutlinedTextField(
                            model.email, { model.email = it },
                            Modifier.fillMaxWidth().semantics { contentType = ContentType.EmailAddress },
                            label = { Text("Email") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { if (model.email.isNotBlank()) model.sendCode() }),
                        )
                    }
                    item {
                        Button(model::sendCode, enabled = !model.busy && model.email.isNotBlank()) {
                            Text(if (model.busy) "Sending…" else "Send code")
                        }
                    }
                } else {
                    item { Text("Enter the code from your email.") }
                    item {
                        OutlinedTextField(
                            model.code, { model.code = it }, Modifier.fillMaxWidth(),
                            label = { Text("Code") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { if (model.code.isNotBlank()) model.login() }),
                        )
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(model::login, enabled = !model.busy && model.code.isNotBlank()) {
                                Text(if (model.busy) "Logging in…" else "Log in")
                            }
                            TextButton(model::changeEmail, enabled = !model.busy) { Text("Change email") }
                        }
                    }
                }
                if (notice.isNotEmpty()) item { Notice(notice, noticeIsError) }
            } else {
                item {
                    Heading(model.vacuum.orEmpty().ifBlank { "Choose your vacuum" }, MaterialTheme.typography.headlineMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({
                            val manager = AppWidgetManager.getInstance(context)
                            val component = ComponentName(context, RoboWidgetReceiver::class.java)
                            pinMessage = if (manager.isRequestPinAppWidgetSupported &&
                                manager.requestPinAppWidget(component, null, null)) "" else "Add ${context.getString(R.string.app_name)} from your launcher’s widget picker."
                        }) { Text("Add widget") }
                        TextButton({ model.refresh() }, enabled = !model.busy) { Text(if (model.busy) "Working…" else "Refresh routines") }
                    }
                    if (pinMessage.isNotEmpty()) Notice(pinMessage, isError = false)
                    // Next to the button that caused it: below the routines it could be off screen.
                    if (notice.isNotEmpty()) Notice(notice, noticeIsError)
                }
                item {
                    Heading("Routines", MaterialTheme.typography.titleLarge)
                    if (routines.count { it.visible } > WidgetGrid.MAX_ROUTINES) Text("The widget shows the first four.")
                }
                itemsIndexed(routines, key = { _, routine -> routine.id }) { index, routine ->
                    val name = Labels.displayName(routine, routines)
                    RoutineRow(
                        routine, name, enabled = !model.busy, isFirst = index == 0, isLast = index == routines.lastIndex,
                        edit = { editing = routine to name }, move = { model.move(routines, index, it) },
                        show = { model.update(routine.copy(visible = it)) },
                    )
                }
                lastAction?.let { action ->
                    item { Heading("Last action", MaterialTheme.typography.titleMedium); Text(action) }
                }
                item { Text("Sent means Roborock's cloud accepted it, not that the vacuum moved.", style = MaterialTheme.typography.bodySmall) }
            }
        }
    } }
    editing?.let { (routine, name) -> EditRoutine(routine, name, { editing = null }, { model.update(it); editing = null }) }
    if (logout) AlertDialog(
        onDismissRequest = { logout = false }, title = { Text("Log out?") },
        text = { Text("Log in again to control the vacuum from the widget.") },
        confirmButton = { TextButton({ model.logout(); logout = false }) { Text("Log out") } },
        dismissButton = { TextButton({ logout = false }) { Text("Cancel") } },
    )
    if (model.candidates.isNotEmpty()) AlertDialog(
        onDismissRequest = model::dismissPicker, title = { Text("Choose your vacuum") },
        text = {
            LazyColumn {
                items(model.candidates.size) { index ->
                    val candidate = model.candidates[index]
                    TextButton({ model.refresh(candidate) }) { Text(candidate.name) }
                }
            }
        },
        confirmButton = { TextButton(model::dismissPicker) { Text("Cancel") } },
    )
}

private val MAX_CONTENT_WIDTH = 600.dp
private const val LARGE_TEXT = 1.5f

@Composable
private fun Heading(text: String, style: TextStyle) = Text(text, Modifier.semantics { heading() }, style = style)

/** What an action led to. A screen reader says it without having to find it. */
@Composable
private fun Notice(text: String, isError: Boolean) = Text(
    text, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
)

@Composable
private fun RoutineRow(
    routine: RoutineEntry, name: String, enabled: Boolean, isFirst: Boolean, isLast: Boolean,
    edit: () -> Unit, move: (Int) -> Unit, show: (Boolean) -> Unit,
) {
    val title = @Composable { modifier: Modifier ->
        Row(
            modifier.heightIn(min = 48.dp)
                .clickable(enabled = enabled, onClickLabel = "Edit name and emoji", role = Role.Button, onClick = edit)
                .padding(start = 12.dp, end = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(Labels.emoji(routine), style = MaterialTheme.typography.titleLarge)
            Text(name, style = MaterialTheme.typography.titleMedium)
        }
    }
    val controls = @Composable {
        IconButton({ move(-1) }, Modifier.semantics { contentDescription = "Move $name up" }, enabled && !isFirst) {
            RoundedArrow(up = true, enabled = enabled && !isFirst)
        }
        IconButton({ move(1) }, Modifier.semantics { contentDescription = "Move $name down" }, enabled && !isLast) {
            RoundedArrow(up = false, enabled = enabled && !isLast)
        }
        Switch(routine.visible, show, Modifier.semantics { contentDescription = "Show $name in widget" }, enabled = enabled)
    }
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        val padding = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
        // Large text needs the whole width, or names break in the middle of a word.
        if (LocalDensity.current.fontScale >= LARGE_TEXT) {
            Column(padding) {
                title(Modifier.fillMaxWidth())
                Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) { controls() }
            }
        } else {
            Row(padding, verticalAlignment = Alignment.CenterVertically) {
                title(Modifier.weight(1f))
                controls()
            }
        }
    }
}

@Composable
private fun EditRoutine(routine: RoutineEntry, shownName: String, dismiss: () -> Unit, save: (RoutineEntry) -> Unit) {
    var name by remember { mutableStateOf(shownName) }
    var emoji by remember { mutableStateOf(Labels.emoji(routine)) }
    AlertDialog(
        onDismissRequest = dismiss, title = { Text("Edit routine") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(
                    // Typing after the old emoji replaces it, so there is no need to delete first.
                    emoji, { typed -> emoji = Labels.graphemes(typed).lastOrNull().orEmpty() },
                    label = { Text("Emoji") }, singleLine = true,
                    isError = !Labels.isSingleEmoji(emoji),
                    supportingText = { if (!Labels.isSingleEmoji(emoji)) Text("Type one emoji") },
                )
            }
        },
        confirmButton = {
            TextButton(
                { save(Labels.edited(routine, shownName, name, emoji)) },
                enabled = name.isNotBlank() && Labels.isSingleEmoji(emoji),
            ) { Text("Save") }
        },
        dismissButton = { TextButton(dismiss) { Text("Cancel") } },
    )
}

@Composable
private fun RoundedMenuGlyph() {
    val ink = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.size(24.dp)) {
        for (y in listOf(.25f, .5f, .75f)) drawCircle(ink, 1.65.dp.toPx(), Offset(size.width / 2, size.height * y))
    }
}

@Composable
private fun RoundedArrow(up: Boolean, enabled: Boolean) {
    val ink = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else .38f)
    Canvas(Modifier.size(20.dp)) {
        val x = size.width / 2
        val tip = size.height * if (up) .24f else .76f
        val end = size.height - tip
        val bend = size.height / 2
        val stroke = 1.65.dp.toPx()
        drawLine(ink, Offset(x, tip), Offset(x, end), stroke, StrokeCap.Round)
        drawLine(ink, Offset(x, tip), Offset(x - size.width * .25f, bend), stroke, StrokeCap.Round)
        drawLine(ink, Offset(x, tip), Offset(x + size.width * .25f, bend), stroke, StrokeCap.Round)
    }
}
