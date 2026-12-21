package kr.co.kinelo.facefitness.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kr.co.kinelo.facefitness.BuildConfig
import kr.co.kinelo.facefitness.R
import kr.co.kinelo.facefitness.camera.FaceCamera
import kr.co.kinelo.facefitness.camera.FaceMesh
import kr.co.kinelo.facefitness.core.CapturePhase
import kr.co.kinelo.facefitness.core.FaceMeasureFrame
import kr.co.kinelo.facefitness.core.FaceMeasureMode
import kr.co.kinelo.facefitness.core.FacePair
import kr.co.kinelo.facefitness.core.JawPoint
import kr.co.kinelo.facefitness.core.MotionCapture
import kr.co.kinelo.facefitness.core.MotionResult
import kr.co.kinelo.facefitness.core.RestCapture
import kr.co.kinelo.facefitness.core.RestReading
import kr.co.kinelo.facefitness.core.faceMeasureFixture
import kr.co.kinelo.facefitness.core.restReading
import java.util.Locale
import kotlin.math.abs

private val Mint = Color(0xFF75E8CC)
private val Orange = Color(0xFFFFB45F)
private val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 5f))
/** Mirror display only: movement from the starting expression is drawn this many times larger. */
private const val MIRROR_MOTION_GAIN = 3.0
private fun pct(v: Double) = String.format(Locale.KOREA, "%.1f%%", v * 100)

@Composable
internal fun FaceMeasureScreen(mode: FaceMeasureMode, qaFixture: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val camera = remember(context) { FaceCamera(context) }
    val isRest = mode == FaceMeasureMode.REST
    val isBrow = mode == FaceMeasureMode.BROWS
    val target = if (isBrow) "눈썹" else "입꼬리"
    val title = when (mode) {
        FaceMeasureMode.BROWS -> "눈썹 움직임 측정"
        FaceMeasureMode.MOUTH -> "입 주변 움직임 측정"
        FaceMeasureMode.REST -> "정적 얼굴 측정"
    }
    val fixture = BuildConfig.DEBUG && qaFixture
    var rest by remember { mutableStateOf(RestCapture()) }
    var motion by remember(mode) { mutableStateOf(MotionCapture(mode)) }
    var revision by remember { mutableIntStateOf(0) }
    var fixtureRun by remember { mutableIntStateOf(0) }
    var motionResult by remember { mutableStateOf(false) }
    var askMirror by remember { mutableStateOf(false) }
    var fixtureFrame by remember { mutableStateOf<FaceMeasureFrame?>(if (fixture) faceMeasureFixture(mode = mode) else null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!camera.isOn) return@rememberLauncherForActivityResult
        if (granted) camera.start(owner) else camera.markDenied()
    }
    fun openMirror() {
        camera.markRequesting()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) camera.start(owner)
        else permission.launch(Manifest.permission.CAMERA)
    }
    fun stop() {
        camera.stop()
        if (isRest) rest.cancel() else if (motion.phase != CapturePhase.COMPLETE) motion.cancel()
        revision++
    }
    DisposableEffect(owner, camera, rest, motion) {
        val watcher = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) stop() }
        owner.lifecycle.addObserver(watcher)
        onDispose { owner.lifecycle.removeObserver(watcher) }
    }
    DisposableEffect(camera) { onDispose { camera.release() } }
    LaunchedEffect(camera) {
        while (true) { delay(200); camera.expireObservation() }
    }
    LaunchedEffect(camera, rest, motion) {
        if (!fixture) snapshotFlow { camera.mesh }.collect { mesh ->
            val frame = mesh?.let { FaceMeasureFrame.from(it.points, it.imageWidth, it.imageHeight) }
            if (isRest) rest.observe(frame, mesh?.timestamp ?: 0.0, mesh?.trackId)
            else motion.observe(frame, mesh?.timestamp ?: 0.0, mesh?.trackId)
            revision++
        }
    }
    LaunchedEffect(fixtureRun) {
        if (!fixture || fixtureRun == 0) return@LaunchedEffect
        if (isRest) {
            for (i in 0..25) {
                if (rest.phase != CapturePhase.RECORDING && rest.phase != CapturePhase.CALIBRATING) break
                rest.observe(fixtureFrame, i * 0.09, fixtureRun)
                revision++
                delay(32)
            }
        } else {
            for (i in 0..8) {
                motion.observe(fixtureFrame, i * 0.10, fixtureRun)
                revision++
                delay(30)
            }
            for (i in 1..24) {
                if (motion.phase != CapturePhase.RECORDING) break
                val sample = faceMeasureFixture(step = i, total = 24, mode = mode)
                fixtureFrame = sample
                motion.observe(sample, 0.8 + i * 0.09, fixtureRun)
                revision++
                delay(35)
            }
            motion.finish()
            revision++
        }
    }
    val phase = remember(revision, rest, motion) { if (isRest) rest.phase else motion.phase }
    val mesh = camera.mesh
    val frame = if (fixture) fixtureFrame else mesh?.let { FaceMeasureFrame.from(it.points, it.imageWidth, it.imageHeight) }
    val showRestResult = isRest && phase == CapturePhase.COMPLETE
    LaunchedEffect(showRestResult) { if (showRestResult && !fixture) camera.stop() }
    val canStart = fixture || if (isRest) frame?.restEligible == true && frame.restReading() != null else frame != null
    val action = when {
        showRestResult -> if (rest.readings.size < 3) "${rest.readings.size + 1}회차 준비" else "새로 측정"
        motionResult -> "다시 측정"
        phase == CapturePhase.COMPLETE -> "측정 결과 보기"
        phase == CapturePhase.RECORDING && !isRest -> "여기까지 측정"
        phase == CapturePhase.CALIBRATING -> "측정 취소"
        phase == CapturePhase.RECORDING -> null
        canStart -> "측정 시작"
        else -> null
    }
    Page(title, onBack = onBack, bottomBar = {
        if (action != null) Box(Modifier.fillMaxWidth().background(Brand.surface).navigationBarsPadding().padding(16.dp)) {
            PrimaryButton(action) {
                if (showRestResult) {
                    if (rest.readings.size == 3) rest = RestCapture() else rest.prepareNext()
                } else if (motionResult) {
                    motion = MotionCapture(mode); motionResult = false
                } else when (phase) {
                    CapturePhase.COMPLETE -> { motionResult = true; camera.stop() }
                    CapturePhase.RECORDING -> if (!isRest) motion.finish()
                    CapturePhase.CALIBRATING -> if (isRest) rest.cancel() else motion.cancel()
                    else -> {
                        if (isRest) rest.start() else motion.start()
                        if (fixture) { fixtureFrame = faceMeasureFixture(mode = mode); fixtureRun++ }
                    }
                }
                revision++
            }
        }
    }) {
        if (fixture) { Footnote("합성 데이터 · QA 미리보기", Mint); Spacer(Modifier.height(10.dp)) }
        when {
            showRestResult -> rest.readings.lastOrNull()?.let { ThermometerRestResult(it, rest.readings.size, rest.spread) }
            motionResult -> motion.result?.let { FaceMoveResult(it, target) }
            else -> {
                val instruction = when (phase) {
                    CapturePhase.RETRY -> "측정 불충분 · 정면을 보고 다시 해보세요"
                    CapturePhase.CALIBRATING -> "시작 위치를 잡는 중이에요"
                    CapturePhase.RECORDING -> if (isRest) "2초 동안 그대로 있어요" else if (isBrow) "눈썹을 천천히 올렸다 내려보세요" else "작게 미소 지었다가 편하게 풀어주세요"
                    CapturePhase.COMPLETE -> "경로를 기록했어요"
                    CapturePhase.READY -> if (isRest) "입을 가볍게 다물고 편안하게 정면을 보세요" else "정면을 보고 표정에 힘을 빼주세요"
                }
                Text(instruction, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(12.dp))
                MeasureMirror(camera, mesh, frame, mode, motion.neutral, motion.samples, fixture)
                Spacer(Modifier.height(10.dp))
                if (isRest) Footnote("점선: 눈의 수평선과 얼굴 중심선 · 색 점: 측정 위치")
                else {
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        Text("왼쪽 $target", color = Mint, fontSize = 13.sp)
                        Text("오른쪽 $target", color = Orange, fontSize = 13.sp)
                    }
                    Footnote("좌우는 본인 기준 · 움직임은 3배로 확대해 보여요")
                }
                if (isRest && phase == CapturePhase.RECORDING) {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(progress = { rest.progress.toFloat() }, modifier = Modifier.fillMaxWidth())
                }
                if (!fixture) {
                    Spacer(Modifier.height(10.dp))
                    Footnote(camera.message)
                    if (isRest && camera.isOn && !canStart && phase != CapturePhase.RECORDING) Footnote("카메라를 눈높이에 두고 고개를 기울이지 마세요.")
                    TextButton(onClick = { if (camera.isOn) stop() else askMirror = true }) { Text(if (camera.isOn) "거울 끄기" else "거울 켜기") }
                    if (camera.state == FaceCamera.State.DENIED) {
                        TextButton(onClick = {
                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                        }) { Text("카메라 권한 확인") }
                    }
                }
            }
        }
    }
    if (askMirror) AlertDialog(
        onDismissRequest = { askMirror = false },
        title = { Text("거울을 켤까요?") },
        text = { Text("전면 카메라로 움직임을 확인해요. 얼굴 영상, 경로와 측정값은 저장하거나 보내지 않아요.") },
        confirmButton = { TextButton(onClick = { askMirror = false; openMirror() }) { Text("거울 켜기") } },
        dismissButton = { TextButton(onClick = { askMirror = false }) { Text("취소") } },
    )
}

@Composable
private fun MeasureMirror(camera: FaceCamera, mesh: FaceMesh?, frame: FaceMeasureFrame?, mode: FaceMeasureMode,
                          neutral: FacePair?, samples: List<FacePair>, fixture: Boolean) {
    val rest = mode == FaceMeasureMode.REST
    Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(RoundedCornerShape(18.dp)).background(Color(0xFF121314))
        .semantics { contentDescription = "얼굴 기준선과 측정점" }) {
        if (camera.isOn && !fixture) AndroidView(
            factory = { ctx -> PreviewView(ctx).apply {
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                scaleType = PreviewView.ScaleType.FILL_CENTER
                camera.preview.surfaceProvider = surfaceProvider
            } },
            onRelease = { camera.preview.surfaceProvider = null },
            modifier = Modifier.fillMaxSize(),
        ) else Image(painterResource(R.drawable.art_neutral), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        if (frame != null && (fixture || mesh != null)) Canvas(Modifier.fillMaxSize()) {
            fun screen(p: JawPoint): Offset {
                if (fixture) return Offset(size.width * (0.5f + 0.21f * p.x.toFloat()), size.height * (0.43f + 0.21f * p.y.toFloat()))
                val source = requireNotNull(mesh)
                val sourceScale = maxOf(size.width / source.imageWidth, size.height / source.imageHeight)
                val point = frame.imagePoint(p)
                return Offset((size.width - source.imageWidth * sourceScale) / 2 + point.x.toFloat() * sourceScale,
                    (size.height - source.imageHeight * sourceScale) / 2 + point.y.toFloat() * sourceScale)
            }
            fun link(a: JawPoint, b: JawPoint, color: Color, dashed: Boolean = false) {
                drawLine(Color.Black.copy(alpha = .75f), screen(a), screen(b), 7.5.dp.toPx(), StrokeCap.Round)
                drawLine(color, screen(a), screen(b), 3.5.dp.toPx(), StrokeCap.Round, pathEffect = if (dashed) dash else null)
            }
            fun dot(p: JawPoint, color: Color) {
                drawCircle(Color.Black, 9.dp.toPx(), screen(p)); drawCircle(color, 6.dp.toPx(), screen(p))
            }
            if (rest) {
                link(JawPoint(-0.61, 0.0), JawPoint(0.61, 0.0), Color.White, true)
                link(JawPoint(0.0, -0.49), JawPoint(0.0, 1.84), Color.White, true)
                link(frame.brows.left, frame.brows.right, Mint)
                link(frame.corners.left, frame.corners.right, Orange)
                dot(frame.brows.left, Mint); dot(frame.brows.right, Mint)
                dot(frame.corners.left, Orange); dot(frame.corners.right, Orange); dot(frame.chin, Color.White)
            } else {
                val points = if (mode == FaceMeasureMode.BROWS) frame.brows else frame.corners
                if (neutral != null) {
                    fun plus(a: JawPoint, b: JawPoint) = JawPoint(a.x + MIRROR_MOTION_GAIN * b.x, a.y + MIRROR_MOTION_GAIN * b.y)
                    fun minus(a: JawPoint, b: JawPoint) = JawPoint(a.x - b.x, a.y - b.y)
                    fun trail(points: List<JawPoint>, color: Color) {
                        if (points.size < 2) return
                        val path = Path().apply {
                            screen(points.first()).let { moveTo(it.x, it.y) }
                            points.drop(1).forEach { p -> screen(p).let { lineTo(it.x, it.y) } }
                        }
                        drawPath(path, Color.Black.copy(alpha = .75f), style = Stroke(7.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                        drawPath(path, color, style = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                    trail(samples.map { plus(neutral.left, it.left) }, Mint)
                    trail(samples.map { plus(neutral.right, it.right) }, Orange)
                    drawCircle(Color.White, 5.dp.toPx(), screen(neutral.left), style = Stroke(2.dp.toPx()))
                    drawCircle(Color.White, 5.dp.toPx(), screen(neutral.right), style = Stroke(2.dp.toPx()))
                    dot(plus(neutral.left, minus(points.left, neutral.left)), Mint)
                    dot(plus(neutral.right, minus(points.right, neutral.right)), Orange)
                } else {
                    dot(points.left, Mint); dot(points.right, Orange)
                }
            }
        }
    }
}

@Composable
private fun ThermometerRestResult(result: RestReading, n: Int, spread: RestReading?) {
    Text("${n}회차 결과", fontSize = 29.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(12.dp))
    Card {
        fun direction(v: Double, a: String, b: String) = if (abs(v) < .0005) "차이 없음" else if (v > 0) a else b
        LabeledRow("눈썹 높이 차이", "${pct(abs(result.brows))} · ${direction(result.brows, "왼쪽이 높음", "오른쪽이 높음")}")
        LabeledRow("입꼬리 높이 차이", "${pct(abs(result.corners))} · ${direction(result.corners, "왼쪽이 높음", "오른쪽이 높음")}")
        LabeledRow("턱끝 중심선 차이", "${pct(abs(result.chin))} · ${direction(result.chin, "왼쪽으로", "오른쪽으로")}")
    }
    Spacer(Modifier.height(12.dp))
    if (spread != null) Card {
        Text("3회 반복 비교", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
        Footnote("세 번 측정한 값의 최댓값과 최솟값 차이")
        fun pp(v: Double) = String.format(Locale.KOREA, "%.1f %%p", v * 100)
        LabeledRow("눈썹", pp(spread.brows)); LabeledRow("입꼬리", pp(spread.corners)); LabeledRow("턱끝", pp(spread.chin))
    }
    Spacer(Modifier.height(12.dp))
    Footnote("눈 사이 거리 대비 위치 차이예요. 정상 여부를 판정하지 않아요.")
}

@Composable
private fun FaceMoveResult(result: MotionResult, target: String) {
    Text("$target 움직임 결과", fontSize = 29.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(12.dp))
    val peak = maxOf(.025, result.leftPeak, result.rightPeak)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) { PathPlot("왼쪽 $target", result.samples.map { it.left }, result.leftPeak, peak, Mint) }
        Column(Modifier.weight(1f)) { PathPlot("오른쪽 $target", result.samples.map { it.right }, result.rightPeak, peak, Orange) }
    }
    Spacer(Modifier.height(12.dp))
    Footnote("양쪽은 같은 눈금으로 표시해요. 최대 이동은 시작 표정에서 가장 멀어진 거리를 눈 사이 거리의 비율로 나타낸 값이에요.")
}

@Composable
private fun PathPlot(title: String, points: List<JawPoint>, peak: Double, common: Double, color: Color) {
    Card {
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Canvas(Modifier.fillMaxWidth().height(102.dp)) {
            val middle = Offset(size.width / 2, size.height / 2)
            val unit = minOf(size.width, size.height) * .40f / common.toFloat()
            fun screen(p: JawPoint) = Offset(middle.x + p.x.toFloat() * unit, middle.y + p.y.toFloat() * unit)
            drawLine(Brand.secondary, Offset(0f, middle.y), Offset(size.width, middle.y), pathEffect = dash)
            drawLine(Brand.secondary, Offset(middle.x, 0f), Offset(middle.x, size.height), pathEffect = dash)
            if (points.size > 1) {
                val path = Path().apply { val first = screen(points.first()); moveTo(first.x, first.y); points.drop(1).forEach { val p = screen(it); lineTo(p.x, p.y) } }
                drawPath(path, color, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
            }
            drawCircle(color, 4.dp.toPx(), middle, style = Stroke(1.dp.toPx()))
        }
        Text(pct(peak), color = color, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        Footnote("최대 이동")
    }
}
