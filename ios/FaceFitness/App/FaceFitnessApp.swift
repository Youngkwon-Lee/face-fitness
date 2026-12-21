import SwiftUI

@main
struct FaceFitnessApp: App {
    @StateObject private var history = HistoryStore()
    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(history)
                .tint(Brand.accent)
                .preferredColorScheme(.dark)
        }
    }
}

enum Brand {
    static let accent = Color("AccentColor")
    static let background = Color(uiColor: .systemGroupedBackground)
    static let surface = Color(uiColor: .secondarySystemGroupedBackground)
}

struct PrimaryButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.headline)
            .multilineTextAlignment(.center)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
            .frame(maxWidth: .infinity, minHeight: 52)
            .foregroundStyle(.black)
            .background(Brand.accent.opacity(configuration.isPressed ? 0.75 : 1), in: RoundedRectangle(cornerRadius: 16))
    }
}

/// Keeps primary actions inside the visible safe area while the content above scrolls.
struct PrimaryActionBar: View {
    let title: String
    let identifier: String
    let action: () -> Void

    var body: some View {
        Button(title, action: action)
            .buttonStyle(PrimaryButtonStyle())
            .accessibilityIdentifier(identifier)
            .padding(.horizontal, 20)
            .padding(.vertical, 10)
            .frame(maxWidth: 600)
            .frame(maxWidth: .infinity)
            .background(.bar)
    }
}
