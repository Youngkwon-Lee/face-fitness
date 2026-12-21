import SwiftUI

struct RootView: View {
    @AppStorage("hasSeenWelcome.v1") private var welcomed = false
    @Environment(\.scenePhase) private var scenePhase
    @EnvironmentObject private var history: HistoryStore
    var body: some View {
        TabView {
            NavigationStack { RoutinesView() }
                .tabItem { Label("운동", systemImage: "face.smiling") }
            NavigationStack { HistoryView() }
                .tabItem { Label("기록", systemImage: "clock.arrow.circlepath") }
            NavigationStack { SettingsView() }
                .tabItem { Label("설정", systemImage: "gearshape") }
        }
        .fullScreenCover(isPresented: Binding(get: { !welcomed }, set: { if !$0 { welcomed = true } })) {
            NavigationStack { WelcomeView { welcomed = true } }
                .interactiveDismissDisabled()
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { history.reload() }
        }
    }
}

struct WelcomeView: View {
    let onContinue: () -> Void
    @Environment(\.verticalSizeClass) private var verticalSizeClass
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 28) {
                Color.clear
                    .frame(height: verticalSizeClass == .compact ? 105 : (dynamicTypeSize.isAccessibilitySize ? 128 : 180))
                    .overlay { Image("Neutral").resizable().scaledToFill() }
                    .clipped().accessibilityHidden(true)
                Text("얼굴을 움직이는\n작은 시간")
                    .font(.largeTitle.bold())
                Text("안내를 따라 편안하게 움직이고,\n운동한 시간을 기록하세요.")
                    .font(.title3).foregroundStyle(.secondary)
                VStack(alignment: .leading, spacing: 18) {
                    Label("로그인 없이 바로 시작", systemImage: "person.crop.circle.badge.checkmark")
                    Label("운동 기록은 이 기기에만 저장", systemImage: "iphone")
                    Label("원할 때 켜는 얼굴 메쉬와 추정 횟수", systemImage: "camera")
                }
                Text("얼굴 메쉬와 표정 변화는 지원 기기 안에서만 실시간 처리하며 얼굴 데이터는 저장·전송하지 않습니다. 횟수는 참고용 추정값입니다. 의료적 평가·진단·처방을 제공하지 않으며, 운동 완료는 동작의 정확성을 뜻하지 않습니다.")
                    .font(.footnote).foregroundStyle(.secondary)
                NavigationLink("개인정보 처리방침 보기") { PrivacyView() }
            }
            .padding(24).frame(maxWidth: 560).frame(maxWidth: .infinity)
        }
        .safeAreaInset(edge: .bottom, spacing: 0) {
            PrimaryActionBar(title: "시작하기", identifier: "welcome.continue", action: onContinue)
        }
        .background(Brand.background)
        .navigationTitle("Face Fitness").navigationBarTitleDisplayMode(.inline)
    }
}
