package com.example

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

// Model containing drawing stroke details
data class DrawingStroke(
    val points: List<Offset>,
    val color: Color,
    val width: Float,
    val isEraser: Boolean,
    val cap: StrokeCap = StrokeCap.Round
)

// Main drawing ViewModel to isolate business logic and persist state across config changes
class DrawViewModel : ViewModel() {
    private val _strokes = MutableStateFlow<List<DrawingStroke>>(emptyList())
    val strokes = _strokes.asStateFlow()

    private val _currentPoints = MutableStateFlow<List<Offset>>(emptyList())
    val currentPoints = _currentPoints.asStateFlow()

    // Undo/Redo tracking stacks
    private val undoHistory = mutableListOf<List<DrawingStroke>>()
    private val redoHistory = mutableListOf<List<DrawingStroke>>()

    private val _strokeColor = MutableStateFlow(Color(0xFFE53935)) // Standard Red
    val strokeColor = _strokeColor.asStateFlow()

    private val _strokeWidth = MutableStateFlow(12f)
    val strokeWidth = _strokeWidth.asStateFlow()

    private val _strokeCap = MutableStateFlow(StrokeCap.Round)
    val strokeCap = _strokeCap.asStateFlow()

    private val _isEraser = MutableStateFlow(false)
    val isEraser = _isEraser.asStateFlow()

    private val _canUndo = MutableStateFlow(false)
    val canUndo = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo = _canRedo.asStateFlow()

    private fun updateHistoryStates() {
        _canUndo.value = undoHistory.isNotEmpty()
        _canRedo.value = redoHistory.isNotEmpty()
    }

    fun updateColor(color: Color) {
        _strokeColor.value = color
        _isEraser.value = false // Exit eraser mode when picking color
    }

    fun updateWidth(width: Float) {
        _strokeWidth.value = width
    }

    fun updateCap(cap: StrokeCap) {
        _strokeCap.value = cap
    }

    fun setEraserMode(enabled: Boolean) {
        _isEraser.value = enabled
    }

    fun startStroke(position: Offset) {
        // Capture snapshot before modifying strokes list
        undoHistory.add(_strokes.value.toList())
        redoHistory.clear()
        _currentPoints.value = listOf(position)
        updateHistoryStates()
    }

    fun dragStroke(position: Offset) {
        _currentPoints.update { points ->
            if (points.isNotEmpty()) {
                val last = points.last()
                val distSq = (last.x - position.x) * (last.x - position.x) + 
                             (last.y - position.y) * (last.y - position.y)
                if (distSq < 16f) return@update points // 4px response filtering
            }
            points + position
        }
    }

    fun endStroke() {
        val points = _currentPoints.value
        if (points.isNotEmpty()) {
            val newStroke = DrawingStroke(
                points = points,
                color = _strokeColor.value,
                width = _strokeWidth.value,
                isEraser = _isEraser.value,
                cap = _strokeCap.value
            )
            _strokes.update { it + newStroke }
            _currentPoints.value = emptyList()
        } else {
            // Drop empty action snapshot
            if (undoHistory.isNotEmpty()) {
                undoHistory.removeAt(undoHistory.size - 1)
            }
        }
        updateHistoryStates()
    }

    fun undo() {
        if (undoHistory.isNotEmpty()) {
            val previousState = undoHistory.removeAt(undoHistory.size - 1)
            redoHistory.add(_strokes.value.toList())
            _strokes.value = previousState
            updateHistoryStates()
        }
    }

    fun redo() {
        if (redoHistory.isNotEmpty()) {
            val nextState = redoHistory.removeAt(redoHistory.size - 1)
            undoHistory.add(_strokes.value.toList())
            _strokes.value = nextState
            updateHistoryStates()
        }
    }

    fun clearAll() {
        if (_strokes.value.isNotEmpty()) {
            undoHistory.add(_strokes.value.toList())
            redoHistory.clear()
            _strokes.value = emptyList()
            updateHistoryStates()
        }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                Scaffold(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF0F172A)) // Undercoat slate
                ) { innerPadding ->
                    DrawingAppScreen(
                        modifier = Modifier.padding(innerPadding)
                    )
                }
            }
        }
    }
}

@Composable
fun DrawingAppScreen(
    modifier: Modifier = Modifier,
    viewModel: DrawViewModel = viewModel()
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val strokes by viewModel.strokes.collectAsState()
    val currentPoints by viewModel.currentPoints.collectAsState()
    val strokeColor by viewModel.strokeColor.collectAsState()
    val strokeWidth by viewModel.strokeWidth.collectAsState()
    val strokeCap by viewModel.strokeCap.collectAsState()
    val isEraser by viewModel.isEraser.collectAsState()
    val canUndo by viewModel.canUndo.collectAsState()
    val canRedo by viewModel.canRedo.collectAsState()

    var canvasWidth by remember { mutableStateOf(100) }
    var canvasHeight by remember { mutableStateOf(100) }
    var showCustomSpectrum by remember { mutableStateOf(false) }

    // Color presets following Sleek Interface Theme specifications
    val colorPresets = remember {
        listOf(
            Color(0xFF000000), // Elegant Black
            Color(0xFFFF5252), // Vibrant Coral Red
            Color(0xFF4CAF50), // Fresh Forest Green
            Color(0xFF2196F3), // Electric Sky Blue
            Color(0xFFFFEB3B), // Soft Sun Yellow
            Color(0xFF9C27B0), // Royal Vivid Purple
            Color(0xFFFF9800)  // Sleek Bold Orange
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFFFEF7FF)) // Sleek Interface backdrop
            .padding(top = 12.dp, start = 16.dp, end = 16.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Styled Top Tool Area / Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight()
                .padding(bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(Color(0xFF6750A4), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Brush Indicator",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column {
                    Text(
                        text = "SketchPad",
                        color = Color(0xFF1D1B20),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = (-0.5).sp,
                        modifier = Modifier.testTag("app_title")
                    )
                    Text(
                        text = if (isEraser) "Eraser Mode" else "Brush Mode",
                        color = Color(0xFF6750A4),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Quick Operations Row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(
                    onClick = { viewModel.undo() },
                    enabled = canUndo,
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = Color(0xFFF3EDF7),
                        contentColor = Color(0xFF6750A4),
                        disabledContainerColor = Color(0xFFF3EDF7).copy(alpha = 0.5f),
                        disabledContentColor = Color(0xFF6750A4).copy(alpha = 0.3f)
                    ),
                    modifier = Modifier
                        .size(38.dp)
                        .testTag("undo_button")
                ) {
                    Canvas(modifier = Modifier.size(16.dp)) {
                        val path = Path().apply {
                            moveTo(size.width * 0.8f, size.height * 0.5f)
                            quadraticTo(size.width * 0.8f, size.height * 0.2f, size.width * 0.5f, size.height * 0.2f)
                            lineTo(size.width * 0.5f, size.height * 0.05f)
                            lineTo(size.width * 0.15f, size.height * 0.3f)
                            lineTo(size.width * 0.5f, size.height * 0.55f)
                            lineTo(size.width * 0.5f, size.height * 0.4f)
                            quadraticTo(size.width * 0.65f, size.height * 0.4f, size.width * 0.65f, size.height * 0.5f)
                        }
                        val drawColor = if (canUndo) Color(0xFF6750A4) else Color(0xFF6750A4).copy(alpha = 0.3f)
                        drawPath(
                            path = path,
                            color = drawColor,
                            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                }

                IconButton(
                    onClick = { viewModel.redo() },
                    enabled = canRedo,
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = Color(0xFFF3EDF7),
                        contentColor = Color(0xFF6750A4),
                        disabledContainerColor = Color(0xFFF3EDF7).copy(alpha = 0.5f),
                        disabledContentColor = Color(0xFF6750A4).copy(alpha = 0.3f)
                    ),
                    modifier = Modifier
                        .size(38.dp)
                        .testTag("redo_button")
                ) {
                    Canvas(modifier = Modifier.size(16.dp)) {
                        val path = Path().apply {
                            moveTo(size.width * 0.2f, size.height * 0.5f)
                            quadraticTo(size.width * 0.2f, size.height * 0.2f, size.width * 0.5f, size.height * 0.2f)
                            lineTo(size.width * 0.5f, size.height * 0.05f)
                            lineTo(size.width * 0.85f, size.height * 0.3f)
                            lineTo(size.width * 0.5f, size.height * 0.55f)
                            lineTo(size.width * 0.5f, size.height * 0.4f)
                            quadraticTo(size.width * 0.35f, size.height * 0.4f, size.width * 0.35f, size.height * 0.5f)
                        }
                        val drawColor = if (canRedo) Color(0xFF6750A4) else Color(0xFF6750A4).copy(alpha = 0.3f)
                        drawPath(
                            path = path,
                            color = drawColor,
                            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                }

                IconButton(
                    onClick = {
                        shareDrawing(context, strokes, canvasWidth, canvasHeight)
                    },
                    enabled = strokes.isNotEmpty(),
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = Color(0xFFE8DEF8),
                        contentColor = Color(0xFF1D192B),
                        disabledContainerColor = Color(0xFFF3EDF7).copy(alpha = 0.5f),
                        disabledContentColor = Color(0xFF6750A4).copy(alpha = 0.3f)
                    ),
                    modifier = Modifier
                        .size(38.dp)
                        .testTag("share_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = "Share",
                        modifier = Modifier.size(16.dp)
                    )
                }

                Button(
                    onClick = { viewModel.clearAll() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFF3EDF7),
                        contentColor = Color(0xFF6750A4)
                    ),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .height(38.dp)
                        .testTag("clear_all_button")
                ) {
                    Text(
                        text = "CLEAR ALL",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp
                    )
                }
            }
        }

        // Sleek Interface Native White Card Canvas
        Card(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .shadow(4.dp, RoundedCornerShape(28.dp))
                .border(1.dp, Color(0xFFCAC4D0), RoundedCornerShape(28.dp))
                .testTag("drawing_board_card"),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White)
                    .clip(RoundedCornerShape(28.dp))
                    .onSizeChanged {
                        canvasWidth = it.width
                        canvasHeight = it.height
                    }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            viewModel.startStroke(down.position)
                            down.consume()

                            while (true) {
                                val event = awaitPointerEvent()
                                val anyDown = event.changes.any { it.pressed }
                                if (anyDown) {
                                    val pointer = event.changes.firstOrNull { it.pressed }
                                    if (pointer != null) {
                                        viewModel.dragStroke(pointer.position)
                                        pointer.consume()
                                    }
                                } else {
                                    viewModel.endStroke()
                                    break
                                }
                            }
                        }
                    }
            ) {
                Canvas(
                    modifier = Modifier.fillMaxSize().testTag("drawing_canvas")
                ) {
                    // Draw historical lines
                    for (stroke in strokes) {
                        val activeColor = if (stroke.isEraser) Color.White else stroke.color
                        
                        if (stroke.points.size < 2) {
                            if (stroke.points.size == 1) {
                                if (stroke.cap == StrokeCap.Square) {
                                    val dotSize = stroke.width
                                    val p = stroke.points[0]
                                    drawRect(
                                        color = activeColor,
                                        topLeft = Offset(p.x - dotSize / 2f, p.y - dotSize / 2f),
                                        size = androidx.compose.ui.geometry.Size(dotSize, dotSize)
                                    )
                                } else {
                                    drawCircle(
                                        color = activeColor,
                                        radius = stroke.width / 2f,
                                        center = stroke.points[0]
                                    )
                                }
                            }
                            continue
                        }

                        val path = Path().apply {
                            val pts = stroke.points
                            moveTo(pts[0].x, pts[0].y)
                            if (pts.size == 2) {
                                lineTo(pts[1].x, pts[1].y)
                            } else {
                                for (i in 0 until pts.size - 1) {
                                    val p0 = pts[i]
                                    val p1 = pts[i + 1]
                                    val midX = (p0.x + p1.x) / 2f
                                    val midY = (p0.y + p1.y) / 2f
                                    quadraticTo(p0.x, p0.y, midX, midY)
                                }
                                lineTo(pts.last().x, pts.last().y)
                            }
                        }

                        drawPath(
                            path = path,
                            color = activeColor,
                            style = Stroke(
                                width = stroke.width,
                                cap = stroke.cap,
                                join = StrokeJoin.Round
                            )
                        )
                    }

                    // Draw current line
                    if (currentPoints.isNotEmpty()) {
                        val activeColor = if (isEraser) Color.White else strokeColor
                        
                        if (currentPoints.size < 2) {
                            if (currentPoints.size == 1) {
                                if (strokeCap == StrokeCap.Square) {
                                    val dotSize = strokeWidth
                                    val p = currentPoints[0]
                                    drawRect(
                                        color = activeColor,
                                        topLeft = Offset(p.x - dotSize / 2f, p.y - dotSize / 2f),
                                        size = androidx.compose.ui.geometry.Size(dotSize, dotSize)
                                    )
                                } else {
                                    drawCircle(
                                        color = activeColor,
                                        radius = strokeWidth / 2f,
                                        center = currentPoints[0]
                                    )
                                }
                            }
                        } else {
                            val path = Path().apply {
                                moveTo(currentPoints[0].x, currentPoints[0].y)
                                for (i in 1 until currentPoints.size) {
                                    lineTo(currentPoints[i].x, currentPoints[i].y)
                                }
                            }
                            drawPath(
                                path = path,
                                color = activeColor,
                                style = Stroke(
                                    width = strokeWidth,
                                    cap = strokeCap,
                                    join = StrokeJoin.Round
                                )
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Bottom Sleek Controls Section (Footer Style)
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight()
                .shadow(12.dp, RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp, bottomStart = 20.dp, bottomEnd = 20.dp))
                .testTag("tool_deck"),
            shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp, bottomStart = 20.dp, bottomEnd = 20.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFFF3EDF7)), // Footer color
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Brush Size Header Layout with inline Pill badge
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "BRUSH SIZE",
                            color = Color(0xFF49454f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        Box(
                            modifier = Modifier
                                .background(Color(0xFFE8DEF8), RoundedCornerShape(12.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "${strokeWidth.toInt()} px",
                                color = Color(0xFF1D192B),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    // Brush Size custom tracking slider
                    Slider(
                        value = strokeWidth,
                        onValueChange = { viewModel.updateWidth(it) },
                        valueRange = 2f..60f,
                        colors = SliderDefaults.colors(
                            thumbColor = Color(0xFF6750A4),
                            activeTrackColor = Color(0xFF6750A4),
                            inactiveTrackColor = Color(0xFFCAC4D0)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("brush_size_slider")
                    )
                }

                // Brush Cap Segment Controls Selector matching Sleek Theme
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "BRUSH CAP STYLE",
                        color = Color(0xFF49454f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            StrokeCap.Round to "Round",
                            StrokeCap.Square to "Square",
                            StrokeCap.Butt to "Butt"
                        ).forEach { (capValue, label) ->
                            val isSelected = strokeCap == capValue
                            Button(
                                onClick = { viewModel.updateCap(capValue) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isSelected) Color(0xFF6750A4) else Color(0xFFE8DEF8),
                                    contentColor = if (isSelected) Color.White else Color(0xFF1D192B)
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .testTag("cap_button_${label.lowercase()}")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Canvas(modifier = Modifier.size(12.dp, 6.dp)) {
                                        drawLine(
                                            color = if (isSelected) Color.White else Color(0xFF1D192B),
                                            start = Offset(0f, size.height / 2),
                                            end = Offset(size.width, size.height / 2),
                                            strokeWidth = 4.dp.toPx(),
                                            cap = capValue
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = label,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }

                // Tools and Color Presets Row Block
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Two Active/Inactive tool toggle boxes
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Drawing Edit Tool Button
                        IconButton(
                            onClick = { viewModel.setEraserMode(false) },
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = if (!isEraser) Color(0xFF6750A4) else Color(0xFFE8DEF8),
                                contentColor = if (!isEraser) Color.White else Color(0xFF1D192B)
                            ),
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .testTag("brush_mode_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Brush Indicator",
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        // Eraser Tool Button (Custom Canvas style vector graphics)
                        IconButton(
                            onClick = { viewModel.setEraserMode(true) },
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = if (isEraser) Color(0xFF6750A4) else Color(0xFFE8DEF8),
                                contentColor = if (isEraser) Color.White else Color(0xFF1D192B)
                            ),
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .testTag("eraser_mode_button")
                        ) {
                            Canvas(modifier = Modifier.size(20.dp)) {
                                val path = Path().apply {
                                    moveTo(size.width * 0.15f, size.height * 0.75f)
                                    lineTo(size.width * 0.55f, size.height * 0.15f)
                                    lineTo(size.width * 0.85f, size.height * 0.45f)
                                    lineTo(size.width * 0.45f, size.height * 0.95f)
                                    close()
                                }
                                val iconColor = if (isEraser) Color.White else Color(0xFF1D192B)
                                drawPath(
                                    path = path,
                                    color = iconColor,
                                    style = Stroke(width = 2.dp.toPx())
                                )
                                drawLine(
                                    color = iconColor,
                                    start = Offset(size.width * 0.35f, size.height * 0.45f),
                                    end = Offset(size.width * 0.65f, size.height * 0.75f),
                                    strokeWidth = 1.5.dp.toPx()
                                )
                            }
                        }
                    }

                    // Vertical Divider matching footer
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(30.dp)
                            .background(Color(0xFFCAC4D0))
                    )

                    // Swatches Color Palette Row
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        colorPresets.forEach { presetColor ->
                            val isSelected = !isEraser && strokeColor == presetColor
                            val borderThickness = if (isSelected) 2.5.dp else 0.dp
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(presetColor)
                                    .then(
                                        if (isSelected) {
                                            Modifier.border(borderThickness, Color(0xFF6750A4), CircleShape)
                                        } else if (presetColor == Color(0xFFFFEB3B)) {
                                            Modifier.border(0.5.dp, Color.LightGray, CircleShape)
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .clickable {
                                        viewModel.updateColor(presetColor)
                                    }
                                    .testTag("preset_color_${presetColor.toArgb()}")
                            )
                        }

                        // Gradient multi-color customize spectrum toggle picker
                        IconButton(
                            onClick = { showCustomSpectrum = !showCustomSpectrum },
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = if (showCustomSpectrum) Color(0xFF6750A4) else Color(0xFFE8DEF8),
                                contentColor = if (showCustomSpectrum) Color.White else Color(0xFF1D192B)
                            ),
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                drawCircle(
                                    brush = Brush.sweepGradient(
                                        listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)
                                    ),
                                    radius = size.width / 2f
                                )
                                // Render modern white plus sign overlay inside
                                drawLine(
                                    color = Color.White,
                                    start = Offset(size.width * 0.35f, size.height * 0.5f),
                                    end = Offset(size.width * 0.65f, size.height * 0.5f),
                                    strokeWidth = 2.dp.toPx()
                                )
                                drawLine(
                                    color = Color.White,
                                    start = Offset(size.width * 0.5f, size.height * 0.35f),
                                    end = Offset(size.width * 0.5f, size.height * 0.65f),
                                    strokeWidth = 2.dp.toPx()
                                )
                            }
                        }
                    }
                }

                // Smooth inline expander spectrum picker
                AnimatedVisibility(visible = showCustomSpectrum) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "CUSTOM COLOR SPECTRUM",
                            color = Color(0xFF49454F),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        ColorSpectrumSlider(
                            selectedColor = strokeColor,
                            isEraser = isEraser,
                            onColorSelected = { viewModel.updateColor(it) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

// Spectrum HSV gradient linear element, fully custom and native drawing
@Composable
fun ColorSpectrumSlider(
    selectedColor: Color,
    isEraser: Boolean,
    onColorSelected: (Color) -> Unit,
    modifier: Modifier = Modifier
) {
    var componentWidth by remember { mutableStateOf(1) }
    val rainbowColors = remember {
        listOf(
            Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red
        )
    }
    val gradientBrush = remember { Brush.horizontalGradient(rainbowColors) }

    // Recover hue angle to align visual pointer smoothly
    val hsv = remember(selectedColor) {
        val fArray = FloatArray(3)
        android.graphics.Color.colorToHSV(selectedColor.toArgb(), fArray)
        fArray
    }
    val currentHue = hsv[0]
    val indicatorRatio = currentHue / 360f

    val sliderHeight = 12.dp

    Box(
        modifier = modifier
            .height(sliderHeight + 8.dp) // extra padding for indicator overshoot
            .fillMaxWidth()
            .onSizeChanged { componentWidth = if (it.width > 0) it.width else 1 }
            .testTag("spectrum_slider_container"),
        contentAlignment = Alignment.CenterStart
    ) {
        // Linear rainbow spectrum path
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(sliderHeight)
                .clip(RoundedCornerShape(sliderHeight / 2))
                .background(gradientBrush)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startRatio = (down.position.x / componentWidth).coerceIn(0f, 1f)
                        onColorSelected(Color.hsv(hue = startRatio * 360f, saturation = 1f, value = 1f))
                        down.consume()

                        while (true) {
                            val event = awaitPointerEvent()
                            val anyDown = event.changes.any { it.pressed }
                            if (anyDown) {
                                val pointer = event.changes.firstOrNull { it.pressed }
                                if (pointer != null) {
                                    val dragRatio = (pointer.position.x / componentWidth).coerceIn(0f, 1f)
                                    onColorSelected(Color.hsv(hue = dragRatio * 360f, saturation = 1f, value = 1f))
                                    pointer.consume()
                                }
                            } else {
                                break
                            }
                        }
                    }
                }
                .testTag("spectrum_gradient_track")
        )

        // Visual Slider Pointer Thumb circle
        val density = LocalDensity.current.density
        val pointerXOffset = (componentWidth * indicatorRatio) / density
        
        Box(
            modifier = Modifier
                .offset(x = (pointerXOffset - 10).dp) // Centers 20dp thumb
                .size(20.dp)
                .shadow(4.dp, CircleShape)
                .clip(CircleShape)
                .background(if (isEraser) Color.Gray else selectedColor)
                .border(2.5.dp, Color.White, CircleShape)
                .testTag("spectrum_slider_thumb")
        )
    }
}

// Global drawing export sharing intent helper definition
private fun shareDrawing(context: Context, strokes: List<DrawingStroke>, width: Int, height: Int) {
    if (strokes.isEmpty()) return

    // Prepares native high quality canvas bitmap buffer
    val safeWidth = if (width > 0) width else 1080
    val safeHeight = if (height > 0) height else 1440
    val bitmap = Bitmap.createBitmap(safeWidth, safeHeight, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    canvas.drawColor(android.graphics.Color.WHITE)

    val paint = android.graphics.Paint().apply {
        style = android.graphics.Paint.Style.STROKE
        strokeJoin = android.graphics.Paint.Join.ROUND
        isAntiAlias = true
    }

    for (stroke in strokes) {
        val activeColor = if (stroke.isEraser) android.graphics.Color.WHITE else stroke.color.toArgb()
        paint.color = activeColor
        paint.strokeWidth = stroke.width
        paint.strokeCap = when (stroke.cap) {
            StrokeCap.Round -> android.graphics.Paint.Cap.ROUND
            StrokeCap.Square -> android.graphics.Paint.Cap.SQUARE
            StrokeCap.Butt -> android.graphics.Paint.Cap.BUTT
            else -> android.graphics.Paint.Cap.ROUND
        }

        if (stroke.points.size < 2) {
            if (stroke.points.size == 1) {
                val p = stroke.points[0]
                if (stroke.cap == StrokeCap.Square) {
                    val dotPaint = android.graphics.Paint().apply {
                        color = activeColor
                        style = android.graphics.Paint.Style.FILL
                        isAntiAlias = true
                    }
                    val half = stroke.width / 2f
                    canvas.drawRect(p.x - half, p.y - half, p.x + half, p.y + half, dotPaint)
                } else {
                    val dotPaint = android.graphics.Paint().apply {
                        color = activeColor
                        style = android.graphics.Paint.Style.FILL
                        isAntiAlias = true
                    }
                    canvas.drawCircle(p.x, p.y, stroke.width / 2f, dotPaint)
                }
            }
            continue
        }

        val path = android.graphics.Path()
        path.moveTo(stroke.points[0].x, stroke.points[0].y)
        for (i in 1 until stroke.points.size) {
            path.lineTo(stroke.points[i].x, stroke.points[i].y)
        }
        canvas.drawPath(path, paint)
    }

    try {
        val cachePath = File(context.cacheDir, "images")
        cachePath.mkdirs()
        val file = File(cachePath, "drawing_masterpiece.png")
        val stream = FileOutputStream(file)
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        stream.close()

        val contentUri = androidx.core.content.FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )

        if (contentUri != null) {
            val shareIntent = Intent().apply {
                action = Intent.ACTION_SEND
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                setDataAndType(contentUri, "image/png")
                putExtra(Intent.EXTRA_STREAM, contentUri)
                type = "image/png"
            }
            context.startActivity(Intent.createChooser(shareIntent, "Share drawing via:"))
        }
    } catch (e: Exception) {
        e.printStackTrace()
        Toast.makeText(context, "Failed to share image: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
    }
}
