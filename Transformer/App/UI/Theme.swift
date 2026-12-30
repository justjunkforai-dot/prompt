import SwiftUI

/// Black glass: charcoal depth behind, translucent surfaces in front, silver instead of colour.
enum Theme {
    static let ink = Color(red: 0.035, green: 0.037, blue: 0.043)
    static let charcoal = Color(red: 0.105, green: 0.109, blue: 0.122)
    static let silver = LinearGradient(colors: [.white, Color(white: 0.68)], startPoint: .top, endPoint: .bottom)
    static let edge = LinearGradient(colors: [.white.opacity(0.28), .white.opacity(0.05), .white.opacity(0.10)], startPoint: .topLeading, endPoint: .bottomTrailing)
}

/// Glass needs something behind it to bend, so the black isn't flat: two very soft pools of light.
struct Backdrop: View {
    var body: some View {
        ZStack {
            LinearGradient(colors: [Theme.charcoal, Theme.ink], startPoint: .top, endPoint: .bottom)
            RadialGradient(colors: [.white.opacity(0.10), .clear], center: .init(x: 0.12, y: 0.02), startRadius: 0, endRadius: 380)
            RadialGradient(colors: [Color(red: 0.55, green: 0.60, blue: 0.72).opacity(0.13), .clear], center: .init(x: 1.0, y: 0.72), startRadius: 0, endRadius: 420)
        }
        .ignoresSafeArea()
        .accessibilityHidden(true)
    }
}

struct GlassSurface: ViewModifier {
    var radius: CGFloat
    var interactive = false
    /// Keeps white text readable when something bright, like a page, is behind the glass.
    var smoked = false

    func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: radius, style: .continuous)
        #if compiler(>=6.2)
        // Over a white page, system glass turns its text black; the smoked kind has to stay dark.
        if #available(iOS 26.0, *), !smoked {
            content.glassEffect(interactive ? .regular.interactive() : .regular, in: shape)
        } else { frosted(content, shape) }
        #else
        frosted(content, shape)
        #endif
    }

    private func frosted(_ content: Content, _ shape: RoundedRectangle) -> some View {
        content
            .background(.black.opacity(smoked ? 0.74 : 0), in: shape)
            .background(.ultraThinMaterial, in: shape)
            .overlay(shape.strokeBorder(Theme.edge, lineWidth: 0.7))
    }
}

extension View {
    /// Floating controls: real glass.
    func glass(_ radius: CGFloat = 22, interactive: Bool = false, smoked: Bool = false) -> some View {
        modifier(GlassSurface(radius: radius, interactive: interactive, smoked: smoked))
    }

    /// Repeated content (rows, format tiles): a quieter pane, cheap enough for long lists.
    func pane(_ radius: CGFloat = 16, pressed: Bool = false) -> some View {
        let shape = RoundedRectangle(cornerRadius: radius, style: .continuous)
        return background(.white.opacity(pressed ? 0.16 : 0.065), in: shape)
            .overlay(shape.strokeBorder(Theme.edge, lineWidth: 0.6))
    }
}

/// The one loud thing on screen: a silver pill with black text.
struct SilverButton: ButtonStyle {
    @Environment(\.isEnabled) private var isEnabled
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.body.weight(.semibold)).foregroundStyle(.black)
            .padding(.horizontal, 24).frame(minHeight: 50)
            .background(Theme.silver, in: Capsule())
            .opacity(!isEnabled ? 0.4 : configuration.isPressed ? 0.75 : 1)
            .scaleEffect(configuration.isPressed ? 0.965 : 1)
            .animation(configuration.isPressed ? .easeOut(duration: 0.12) : .spring(response: 0.36, dampingFraction: 0.6), value: configuration.isPressed)
    }
}

/// White on white can't be read: switches that are on get a grey track.
struct SilverSwitch: ToggleStyle {
    func makeBody(configuration: Configuration) -> some View { Toggle(configuration).toggleStyle(.switch).tint(Color(white: 0.5)) }
}

struct GlassButton: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.body.weight(.medium)).foregroundStyle(.white)
            .padding(.horizontal, 24).frame(minHeight: 50)
            .glass(25, interactive: true)
            .opacity(configuration.isPressed ? 0.75 : 1).scaleEffect(configuration.isPressed ? 0.965 : 1)
            .animation(configuration.isPressed ? .easeOut(duration: 0.12) : .spring(response: 0.36, dampingFraction: 0.6), value: configuration.isPressed)
    }
}

struct TileButton: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .pane(14, pressed: configuration.isPressed)
            .scaleEffect(configuration.isPressed ? 0.96 : 1)
            .animation(.easeOut(duration: 0.12), value: configuration.isPressed)
    }
}
