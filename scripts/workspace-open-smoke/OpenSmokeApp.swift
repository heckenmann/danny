import AppKit
import Darwin
import CoreServices

// This independent probe separates Launch Services registration from the JVM FFM adapter.
let arguments = CommandLine.arguments
if arguments.count == 3 && arguments[1] == "--register-fixture" {
    let url = URL(fileURLWithPath: arguments[2])
    guard let bundle = Bundle(url: url), bundle.bundleIdentifier != nil, bundle.executableURL != nil else {
        FileHandle.standardError.write(Data("The staged fixture is not a valid launchable application bundle.\n".utf8))
        exit(EXIT_FAILURE)
    }
    let status = LSRegisterURL(url as CFURL, true)
    guard status == 0 else {
        FileHandle.standardError.write(Data("Launch Services registration returned OSStatus \(status).\n".utf8))
        exit(EXIT_FAILURE)
    }
    exit(EXIT_SUCCESS)
}
if arguments.count == 3 && arguments[1] == "--default-handler" {
    let file = URL(fileURLWithPath: arguments[2])
    print(NSWorkspace.shared.urlForApplication(toOpen: file)?.resolvingSymlinksInPath().path ?? "")
    exit(EXIT_SUCCESS)
}
if arguments.count == 5 && arguments[1] == "--verify-fixtures" {
    let file = URL(fileURLWithPath: arguments[2])
    let expected = Set(arguments.suffix(2).map { URL(fileURLWithPath: $0).resolvingSymlinksInPath().path })
    for _ in 0..<20 {
        let discovered = Set(NSWorkspace.shared.urlsForApplications(toOpen: file).map { $0.resolvingSymlinksInPath().path })
        if expected.isSubset(of: discovered) { exit(EXIT_SUCCESS) }
        Thread.sleep(forTimeInterval: 0.5)
    }
    let candidates = NSWorkspace.shared.urlsForApplications(toOpen: file)
    let byIdentifier = arguments.suffix(2).map { URL(fileURLWithPath: $0) }.map { url in
        guard let identifier = Bundle(url: url)?.bundleIdentifier else { return false }
        return NSWorkspace.shared.urlForApplication(withBundleIdentifier: identifier) != nil
    }
    FileHandle.standardError.write(Data(
        "Launch Services found \(candidates.count) handlers; fixture identifiers registered: \(byIdentifier).\n".utf8
    ))
    FileHandle.standardError.write(Data("Launch Services did not list both registered fixture apps for a plain-text copy.\n".utf8))
    exit(EXIT_FAILURE)
}

// Report only the received synthetic document. Marker location is derived from the app bundle, not input.
final class OpenSmokeDelegate: NSObject, NSApplicationDelegate {
    func application(_ application: NSApplication, openFiles filenames: [String]) {
        let marker = Bundle.main.bundleURL.deletingPathExtension().appendingPathExtension("opened")
        do {
            try filenames.joined(separator: "\n").write(to: marker, atomically: true, encoding: .utf8)
            application.reply(toOpenOrPrint: .success)
        } catch {
            application.reply(toOpenOrPrint: .failure)
        }
        application.terminate(nil)
    }
}

let application = NSApplication.shared
let delegate = OpenSmokeDelegate()
application.delegate = delegate
application.setActivationPolicy(.accessory)
application.run()
