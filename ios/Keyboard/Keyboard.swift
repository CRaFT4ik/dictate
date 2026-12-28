import UIKit

final class Keyboard: UIInputViewController {
    private let main = UIStackView()
    private let keys = UIStackView()
    private let mic = UIButton(type: .system)
    private let hint = UILabel()
    private let close = UIButton(type: .system)
    private var timer: Timer?
    private var snapshot: Session.Snapshot?
    private var pending: (request: String, document: UUID, before: String?, after: String?)?
    private var layout = 0
    private var upper = false
    private var holding = false
    private var size: NSLayoutConstraint!
    private var toggle = true
    private var lastState = ""
    private let alphabets = [
        ["qwertyuiop", "asdfghjkl", "zxcvbnm"],
        ["йцукенгшщзхъ", "фывапролджэ", "ячсмитьбюё"],
        ["1234567890", ".,?!-:;()@", "әөңҗүһ"]
    ]

    override func viewDidLoad() {
        super.viewDidLoad()
        main.axis = .vertical
        main.spacing = 6
        main.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(main)
        let toolbar = UIStackView(arrangedSubviews: [mic, hint, close])
        toolbar.alignment = .center
        toolbar.spacing = 12
        main.addArrangedSubview(toolbar)
        main.addArrangedSubview(keys)
        keys.axis = .vertical
        keys.spacing = 5
        keys.distribution = .fillEqually
        hint.font = .preferredFont(forTextStyle: .footnote)
        hint.numberOfLines = 3
        hint.adjustsFontSizeToFitWidth = true
        hint.minimumScaleFactor = 0.7
        close.setImage(UIImage(systemName: "xmark.circle"), for: .normal)
        close.accessibilityLabel = tr("recording_cancel")
        close.addTarget(self, action: #selector(closeSession), for: .touchUpInside)
        mic.tintColor = UIColor(red: 0.06, green: 0.2, blue: 0.18, alpha: 1)
        mic.addTarget(self, action: #selector(down), for: .touchDown)
        mic.addTarget(self, action: #selector(up), for: [.touchUpInside, .touchUpOutside, .touchCancel])
        size = mic.widthAnchor.constraint(equalToConstant: 56)
        let height = view.heightAnchor.constraint(equalToConstant: 272)
        height.priority = .defaultHigh
        NSLayoutConstraint.activate([
            height, size, mic.heightAnchor.constraint(equalTo: mic.widthAnchor),
            toolbar.heightAnchor.constraint(equalToConstant: 72),
            main.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 5),
            main.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -5),
            main.topAnchor.constraint(equalTo: view.topAnchor, constant: 4),
            main.bottomAnchor.constraint(equalTo: view.bottomAnchor, constant: -4)
        ])
        layout = Locale.preferredLanguages.first?.hasPrefix("en") == true ? 0 : 1
        rebuild()
    }

    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        let store = hasFullAccess ? Session.store : nil
        store?.set(true, forKey: "keyboardReady")
        toggle = store?.string(forKey: "overlay_toggle") != "false"
        size.constant = CGFloat(Int(store?.string(forKey: "size") ?? "") ?? 56)
        mic.layer.cornerRadius = size.constant / 2
        mic.alpha = 1 - CGFloat(Int(store?.string(forKey: "transparency") ?? "") ?? 0) / 100
        lastState = ""
        refresh()
        timer?.invalidate()
        timer = Timer.scheduledTimer(withTimeInterval: 0.16, repeats: true) { [weak self] _ in self?.refresh() }
    }

    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        if holding { up() }
        pending = nil
        timer?.invalidate()
        timer = nil
    }

    private func refresh() {
        let current = hasFullAccess ? Session.read(Session.Snapshot.self, key: "snapshot") : nil
        snapshot = current.flatMap { abs($0.time.timeIntervalSinceNow) < ($0.state == "result" ? 10 : 3) ? $0 : nil }
        if let result = snapshot, result.state == "result", let p = pending, result.request == p.request {
            pending = nil
            Session.store?.set(p.request, forKey: "received")
            Session.store?.removeObject(forKey: "snapshot")
            let proxy = textDocumentProxy
            if let text = result.text, proxy.documentIdentifier == p.document,
               proxy.documentContextBeforeInput == p.before, proxy.documentContextAfterInput == p.after {
                proxy.insertText(text + " ")
            }
        }
        let state = snapshot?.state ?? (hasFullAccess ? "idle" : "access")
        guard state != lastState else { return }
        lastState = state
        let live = state == "recording"
        let ready = state == "standby"
        close.isHidden = !ready
        mic.isEnabled = live || ready
        let title = live ? "dictate_stop" : (ready ? "dictate_now" : "keyboard_start")
        hint.text = tr(["access": "keyboard_access", "processing": "working", "result": "history_result"][state] ?? title)
        mic.accessibilityLabel = tr(title)
        UIView.transition(with: mic, duration: UIAccessibility.isReduceMotionEnabled ? 0 : 0.2,
                          options: [.transitionCrossDissolve, .allowUserInteraction]) {
            self.mic.setImage(UIImage(systemName: live ? "stop.fill" : "mic.fill"), for: .normal)
            self.mic.backgroundColor = live ? UIColor.systemOrange : UIColor.systemMint
        }
    }

    private func command(_ action: String) {
        guard let session = snapshot?.session else { return }
        let id = UUID().uuidString
        if action == "stop" {
            let proxy = textDocumentProxy
            pending = (id, proxy.documentIdentifier, proxy.documentContextBeforeInput, proxy.documentContextAfterInput)
        }
        Session.send(Session.Command(session: session, request: id, action: action, time: Date()), key: "command")
    }

    @objc private func closeSession() { command("close") }

    @objc private func down() {
        if snapshot?.state == "recording" { command("stop") }
        else if snapshot?.state == "standby" {
            holding = !toggle
            command("start")
        }
        UIView.animate(withDuration: 0.1) { self.mic.transform = CGAffineTransform(scaleX: 0.87, y: 0.87) }
    }

    @objc private func up() {
        if holding { command("stop"); holding = false }
        UIView.animate(withDuration: 0.32, delay: 0, usingSpringWithDamping: 0.62, initialSpringVelocity: 0) {
            self.mic.transform = .identity
        }
    }

    private func rebuild() {
        keys.arrangedSubviews.forEach { $0.removeFromSuperview() }
        var rows = alphabets[layout].map { $0.map { upper ? $0.uppercased() : String($0) } }
        rows[2] = ["⇧"] + rows[2] + ["⌫"]
        rows.append(["🌐", "ABC", "АБВ", "123", "␣", "↵"])
        for labels in rows {
            let row = UIStackView()
            row.spacing = 3
            row.distribution = .fillEqually
            for key in labels {
                let button = UIButton(type: .system)
                button.setTitle(key, for: .normal)
                button.setTitleColor(.label, for: .normal)
                button.backgroundColor = .secondarySystemGroupedBackground
                button.layer.cornerRadius = 6
                if key == "🌐" {
                    button.addTarget(self, action: #selector(handleInputModeList(from:with:)), for: .allTouchEvents)
                } else {
                    button.addAction(UIAction { [weak self] _ in self?.type(key) }, for: .touchUpInside)
                }
                row.addArrangedSubview(button)
            }
            keys.addArrangedSubview(row)
        }
    }

    private func type(_ key: String) {
        switch key {
        case "⇧": upper.toggle(); rebuild()
        case "ABC", "АБВ", "123": layout = ["ABC", "АБВ", "123"].firstIndex(of: key)!; rebuild()
        case "⌫": textDocumentProxy.deleteBackward()
        case "␣": textDocumentProxy.insertText(" ")
        case "↵": textDocumentProxy.insertText("\n")
        default: textDocumentProxy.insertText(key)
        }
    }
}
