import AVFoundation
import Combine
import FaceFitnessCore
import SwiftUI

struct WorkoutView: View {
    @StateObject private var workout: WorkoutController
    @StateObject private var camera = CameraModel()
    @EnvironmentObject private var history: HistoryStore
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase
    @AppStorage("voiceCues") private var voiceCues = true
    @AppStorage("mirrorIntroAccepted.v1") private var mirrorIntroAccepted = false
    @StateObject private var voice = VoiceGuide()
    @State private var confirmingExit = false
    @State private var confirmingMirror = false
    @State private var jawTracker = JawPathTracker()
    @State private var jawTrace: JawTrace?
    @State private var jawFeedback: JawFeedback?
    @State private var jawOpeningNow = false
    private var jawPractice: Bool { workout.movement.id == Catalog.jawOpen.id }
    private let ticks = Timer.publish(every: 0.25, on: .main, in: .common).autoconnect()

    init(routine: Routine, seconds: Int) {
        _workout = StateObject(wrappedValue: WorkoutController(routine: routine, seconds: seconds))
    }
    var body: some View {
        NavigationStack {
            Group {
                if let record = workout.record { summary(record) }
                else { practice }
            }
            .background(Brand.background)
            .navigationTitle(workout.record == nil ? workout.routine.title : "운동 기록")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("닫기") {
                        if workout.saved || workout.clock.activeSeconds < 1 { dismiss() }
                        else { workout.pause(); confirmingExit = true }
                    }.accessibilityIdentifier("workout.close")
                }
            }
        }
        .interactiveDismissDisabled()
        .confirmationDialog("저장하지 않은 운동 시간이 있어요", isPresented: $confirmingExit, titleVisibility: .visible) {
            Button("기록하지 않고 나가기", role: .destructive) { dismiss() }
            Button("계속 보기", role: .cancel) {}
        }
        .alert("거울을 켤까요?", isPresented: $confirmingMirror) {
            Button("거울 없이 계속", role: .cancel) {}
            Button("거울 켜기") { mirrorIntroAccepted = true; camera.toggle(jawMode: jawPractice) }
        } message: {
            Text("전면 카메라로 내 얼굴과 움직임을 볼 수 있어요. 영상은 저장하거나 전송하지 않아요. 거울 없이도 운동할 수 있어요.")
        }
        .onReceive(ticks) { _ in workout.tick(); camera.expireObservation() }
        .onChange(of: scenePhase) { _, phase in
            if phase != .active {
                workout.pause(); camera.suspend(background: phase == .background); voice.stop()
            } else { camera.completePendingPermission() }
        }
        .onChange(of: workout.clock.phase) { _, phase in
            UIApplication.shared.isIdleTimerDisabled = phase == .running && scenePhase == .active
            if phase != .running { voice.stop() }
            if phase == .running { speak(workout.movement.title + ". " + workout.movement.instructions[1]) }
        }
        .onReceive(camera.$observation) { observation in
            workout.observe(observation)
            guard jawPractice else { return }
            if let observation, let jaw = observation.jaw {
                jawTrace = jawTracker.observe(jaw.chin, opening: observation.jawOpen, time: observation.timestamp, anchor: observation.anchorID)
            } else { jawTracker.interrupt(); jawTrace = nil }
            jawFeedback = jawTracker.feedback
            jawOpeningNow = jawTracker.isOpening
        }
        .onChange(of: voiceCues) { _, enabled in if !enabled { voice.stop() } }
        .onChange(of: workout.currentRepetitions) { previous, current in
            if current > previous && workout.clock.phase == .running { speak("\(current)회") }
        }
        .onChange(of: camera.state) { _, state in
            if state == .off { jawTracker.reset(); jawTrace = nil; jawFeedback = nil; jawOpeningNow = false }
        }
        .onChange(of: workout.record?.id) { _, _ in camera.stop() }
        .onDisappear {
            workout.pause(); camera.stop(); voice.stop()
            UIApplication.shared.isIdleTimerDisabled = false
        }
    }

    private var practice: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 22) {
                HStack {
                    Text("\(workout.clock.stepIndex + 1) / \(workout.routine.movements.count) 동작").font(.subheadline.weight(.medium)).foregroundStyle(Brand.accent)
                    Spacer()
                    Text(statusText).font(.subheadline).foregroundStyle(.secondary).accessibilityIdentifier("workout.status")
                }
                let artwork = Image(workout.movement.artwork).resizable().scaledToFit()
                    .accessibilityLabel(workout.movement.title + " 안내 그림")
                let tracking = camera.supportsTracking && (camera.state == .requesting || camera.state == .active)
                Group {
                    if tracking || camera.state == .active {
                        // 3:4 portrait matches the upright front-camera image, so aspect fill does not crop the chin.
                        Color.black.aspectRatio(3 / 4, contentMode: .fit).frame(maxWidth: .infinity).overlay {
                            ZStack {
                                artwork
                                if tracking {
                                    FaceMeshPreview(pipeline: camera.trackingPipeline)
                                    if jawPractice, let jaw = camera.observation?.jaw,
                                       let overlay = camera.trackingPipeline.jawOverlay(for: jaw, trace: jawTrace) {
                                        JawPathOverlay(geometry: overlay).allowsHitTesting(false).accessibilityHidden(true)
                                    }
                                } else {
                                    CameraPreview(session: camera.session).accessibilityLabel("전면 카메라 거울")
                                }
                            }
                        }
                    } else {
                        artwork.frame(maxWidth: .infinity, minHeight: 190, maxHeight: 260)
                    }
                }
                .background(Color.black).clipShape(RoundedRectangle(cornerRadius: 20))
                VStack(alignment: .leading, spacing: 10) {
                    Text(camera.message).font(.footnote).foregroundStyle(.secondary).accessibilityIdentifier("camera.status")
                    if jawPractice {
                        Text("점선은 얼굴 중심선, 실선은 입을 벌릴 때 턱끝이 지나간 길이에요. 편차는 처음 닫았을 때 턱끝에서 옆으로 움직인 거리를 눈 사이 거리의 비율로 표시해요. 경로와 편차는 저장하지 않으며 진단에 쓰지 않아요.")
                            .font(.footnote).foregroundStyle(.secondary).accessibilityIdentifier("jaw.legend")
                        if !camera.supportsTracking {
                            Text("이 기기에서는 턱끝 경로를 추적할 수 없어요. 거울이나 안내 그림으로 계속할 수 있어요.")
                                .font(.footnote).foregroundStyle(.secondary)
                        }
                    }
                    if camera.supportsTracking {
                        Text("추정 횟수 \(workout.currentRepetitions)회")
                            .font(.title2.monospacedDigit().bold()).accessibilityIdentifier("workout.repetitions")
                        Text(camera.observation == nil ? "거울을 켜면 얼굴 메쉬와 움직임 변화를 기기 안에서만 처리해요. 얼굴 데이터는 저장하지 않아요." : "안내 중 움직였다가 편안한 표정으로 돌아온 변화를 셉니다. 일시정지 중에는 세지 않아요. 메쉬는 움직임을 크게 키워 보여줘요.")
                            .font(.footnote).foregroundStyle(.secondary)
                        Text("횟수는 참고용 추정값으로, 놓치거나 중복될 수 있어요. 자연스러운 눈깜박임도 포함될 수 있고 모음 종류는 구분하지 않아요. 횟수를 맞추려고 무리하지 마세요.")
                            .font(.footnote).foregroundStyle(.secondary)
                    }
                    Toggle("음성 안내", isOn: $voiceCues).accessibilityIdentifier("workout.voice")
                    Button("안내 듣기") { voiceCues = true; speak(workout.movement.title + ". " + workout.movement.instructions.joined(separator: " ")) }
                        .frame(minHeight: 44).accessibilityIdentifier("workout.listen")
                    if let error = voice.error { Text(error).font(.footnote).foregroundStyle(.orange) }
                    if camera.state == .denied {
                        Button("설정에서 카메라 권한 확인") {
                            if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
                        }.font(.subheadline).frame(minHeight: 44)
                    }
                }
                Text(workout.movement.title).font(.title2.bold()).accessibilityIdentifier("workout.movement")
                ForEach(Array(workout.movement.instructions.enumerated()), id: \.offset) { index, instruction in
                    HStack(alignment: .top, spacing: 12) {
                        Text("\(index + 1)").font(.subheadline.monospacedDigit()).foregroundStyle(Brand.accent).frame(width: 18)
                        Text(instruction).fixedSize(horizontal: false, vertical: true)
                    }
                }
                VStack(spacing: 8) {
                    Text(workout.clock.phase == .betweenSteps ? "쉬어가도 좋아요" : "남은 안내 시간")
                        .font(.subheadline).foregroundStyle(.secondary)
                    Text(workout.clock.phase == .betweenSteps ? "다음 동작 준비" : "\(workout.clock.remainingSeconds)초")
                        .font(.system(.largeTitle, design: .rounded, weight: .semibold)).monospacedDigit()
                        .accessibilityIdentifier("workout.timer")
                    if workout.clock.phase != .betweenSteps {
                        ProgressView(value: workout.clock.stepElapsed, total: workout.clock.stepDuration)
                            .accessibilityLabel("안내 시간 진행")
                    }
                }.frame(maxWidth: .infinity).padding(.vertical, 8)
                Text("불편하면 바로 멈추세요. 안내 시간이나 동작 크기를 끝까지 채울 필요는 없어요.")
                    .font(.footnote).foregroundStyle(.secondary)
            }
            .padding(24).frame(maxWidth: 600).frame(maxWidth: .infinity)
        }
        .safeAreaInset(edge: .top, spacing: 0) {
            VStack(spacing: 0) {
                mirrorBar
                if jawPractice && camera.supportsTracking && (camera.state == .active || jawFeedback != nil) {
                    jawResultBar
                }
            }
        }
        .safeAreaInset(edge: .bottom) {
            VStack(spacing: 4) {
                Button(primaryTitle) {
                    if workout.clock.phase == .running { workout.pause() }
                    else { workout.start() }
                }.buttonStyle(PrimaryButtonStyle()).accessibilityIdentifier("workout.primary")
                Button("여기까지 기록하기") { workout.finish() }
                    .frame(minHeight: 44).accessibilityIdentifier("workout.finish")
            }.padding(.horizontal).padding(.top, 12).frame(maxWidth: 600).frame(maxWidth: .infinity).background(.bar)
        }
    }
    private var mirrorBar: some View {
        let mirrorIsOn = camera.state == .active || camera.state == .requesting
        return Button {
            if mirrorIsOn || mirrorIntroAccepted { camera.toggle(jawMode: jawPractice) }
            else { confirmingMirror = true }
        } label: {
            Label(mirrorIsOn ? "거울 끄기" : "거울 켜기", systemImage: mirrorIsOn ? "video.slash" : "camera")
                .font(.subheadline.weight(.semibold))
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.bordered)
        .accessibilityIdentifier("camera.toggle")
        .padding(.horizontal, 20)
        .padding(.vertical, 6)
        .frame(maxWidth: 600)
        .frame(maxWidth: .infinity)
        .background(.bar)
    }
    private var jawResultBar: some View {
        VStack(alignment: .leading, spacing: 4) {
            if jawOpeningNow {
                Text("측정 중 · 입을 닫으면 결과가 나와요")
            } else if case let .measured(result) = jawFeedback {
                Text("이번 궤적: \(shapeLabel(result.shape))").fontWeight(.semibold)
                    .accessibilityIdentifier("jaw.result.shape")
                Text("최대 좌우 편차 \(percentage(result.maximum)) · 가장 크게 벌렸을 때 \(percentage(result.atWidestOpening))")
                    .accessibilityIdentifier("jaw.result.deviation")
            } else if jawFeedback == .insufficient {
                Text("측정이 부족했어요. 정면을 보고 천천히 다시 해보세요.")
                    .accessibilityIdentifier("jaw.result.insufficient")
            } else {
                Text(camera.observation?.jaw == nil ? "정면을 보고 두 눈과 턱이 모두 보이게 해 주세요." : "입을 편하게 닫고 잠깐 기다린 뒤 천천히 벌렸다 닫아보세요.")
            }
        }
        .font(.footnote)
        .foregroundStyle(.primary)
        .fixedSize(horizontal: false, vertical: true)
        .frame(maxWidth: 560, alignment: .leading)
        .padding(.horizontal, 20)
        .padding(.vertical, 8)
        .frame(maxWidth: .infinity, alignment: .center)
        .background(Brand.surface)
    }
    private func shapeLabel(_ shape: JawShape) -> String {
        switch shape {
        case .straight: "거의 직선"
        case .cCurve: "한쪽으로 휨 (C자)"
        case .diagonal: "비스듬한 직선"
        case .other: "모양을 구분하기 어려움"
        }
    }
    private func percentage(_ value: Double) -> String {
        value.formatted(.percent.precision(.fractionLength(0)))
    }
    private var primaryTitle: String {
        switch workout.clock.phase {
        case .ready: "안내 시작"
        case .running: "잠깐 쉬기"
        case .paused: "이어서 하기"
        case .betweenSteps: "다음 동작 시작"
        case .finished: "운동 마치기"
        }
    }
    private var statusText: String {
        switch workout.clock.phase {
        case .ready: "준비"
        case .running: "진행 중"
        case .paused: "일시정지"
        case .betweenSteps: "휴식 중"
        case .finished: "마침"
        }
    }
    private func summary(_ record: WorkoutRecord) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 24) {
                Image(systemName: workout.saved ? "checkmark.circle.fill" : "bookmark")
                    .font(.system(size: 42)).foregroundStyle(Brand.accent).accessibilityHidden(true)
                Text(workout.saved ? "이 기기에 기록했어요" : "나를 위한 시간을 남겨요")
                    .font(.largeTitle.bold()).accessibilityIdentifier("summary.title")
                Text(record.routineTitle).font(.title2)
                LabeledContent("움직인 시간", value: "\(record.activeSeconds)초")
                LabeledContent("안내 시간을 마친 동작", value: "\(record.completedSteps) / \(record.plannedSteps)")
                LabeledContent("세션 상태", value: record.isComplete ? "전체 안내 완료" : "중간에 마침")
                if let counts = record.estimatedRepetitions {
                    ForEach(record.movementTitles, id: \.self) { title in
                        if let count = counts[title] { LabeledContent(title, value: "추정 \(count)회") }
                    }
                    Text("추정 횟수는 표정 변화의 참고 기록이며, 운동 수행·정확성이나 임상적 상태를 판정하지 않습니다.").font(.footnote).foregroundStyle(.secondary)
                }
                Text("일시정지와 동작 사이 휴식은 시간에 포함하지 않습니다. 기록은 운동한 시간이며, 동작의 정확성이나 근육 상태에 대한 평가가 아닙니다.")
                    .font(.footnote).foregroundStyle(.secondary)
                if let error = workout.saveError {
                    Label(error, systemImage: "exclamationmark.triangle").foregroundStyle(.orange).accessibilityIdentifier("summary.error")
                }
                if workout.saved {
                    Button("운동 목록으로") { dismiss() }.buttonStyle(PrimaryButtonStyle()).accessibilityIdentifier("summary.done")
                } else if record.isValid {
                    Button(workout.saveError == nil ? "기록 저장" : "저장 다시 시도") { workout.save(to: history) }
                        .buttonStyle(PrimaryButtonStyle()).accessibilityIdentifier("summary.save")
                } else {
                    Text("저장할 운동 시간이 아직 없어요.").foregroundStyle(.secondary)
                    Button("운동 목록으로") { dismiss() }.buttonStyle(PrimaryButtonStyle())
                }
            }.padding(24).frame(maxWidth: 600).frame(maxWidth: .infinity)
        }
    }
    private func speak(_ text: String) {
        guard voiceCues else { return }
        voice.speak(text)
    }
}

private struct JawPathOverlay: View {
    let geometry: JawOverlayGeometry
    var body: some View {
        Canvas { context, size in
            func pixel(_ point: CGPoint) -> CGPoint { CGPoint(x: point.x * size.width, y: point.y * size.height) }
            func line(_ points: [CGPoint]) -> Path {
                Path { path in
                    guard let first = points.first else { return }
                    path.move(to: pixel(first))
                    for point in points.dropFirst() { path.addLine(to: pixel(point)) }
                }
            }
            func stroke(_ path: Path, color: Color, width: CGFloat, dash: [CGFloat] = []) {
                context.stroke(path, with: .color(color), style: StrokeStyle(lineWidth: width, lineCap: .round, lineJoin: .round, dash: dash))
            }
            let center = line(geometry.centerline), trace = line(geometry.path)
            stroke(center, color: .black.opacity(0.75), width: 4, dash: [7,5])
            stroke(center, color: .white, width: 2, dash: [7,5])
            stroke(trace, color: .black.opacity(0.75), width: 6)
            stroke(trace, color: .mint, width: 3)
            let chin = pixel(geometry.chin)
            context.fill(Path(ellipseIn: CGRect(x: chin.x-6, y: chin.y-6, width: 12, height: 12)), with: .color(.black))
            context.fill(Path(ellipseIn: CGRect(x: chin.x-4, y: chin.y-4, width: 8, height: 8)), with: .color(.mint))
        }
    }
}
