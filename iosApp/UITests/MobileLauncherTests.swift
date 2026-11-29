import XCTest

final class MobileLauncherTests: XCTestCase {
    private let password = "Disposable123!"

    override func setUp() {
        continueAfterFailure = false
    }

    func testSimulatedPushOpensGroupFromBackground() throws {
        try XCTSkipUnless(ProcessInfo.processInfo.environment["SECMESSAGE_SIMULATED_PUSH"] == "1",
                          "Run with an external simctl push sender")
        let app = XCUIApplication()
        app.launch()
        let search = element(app, "feed_search")
        if !search.waitForExistence(timeout: 5) {
            enter("taskios", in: element(app, "login_username"), app: app)
            enter(password, in: element(app, "login_password"), app: app)
            element(app, "login_submit").tap()
        }
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        let allow = springboard.alerts.buttons["Allow"]
        if allow.waitForExistence(timeout: 10) { allow.tap() }
        XCTAssertTrue(search.waitForExistence(timeout: 20))
        XCUIDevice.shared.press(.home)
        springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.35, dy: 0.005)).press(
            forDuration: 0.05,
            thenDragTo: springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.35, dy: 0.65))
        )
        let title = "Group notification " + UUID().uuidString.prefix(6)
        print("SECMESSAGE_READY_FOR_SIMULATED_PUSH \(title)")
        let notification = springboard.descendants(matching: .any)[title].firstMatch
        XCTAssertTrue(notification.waitForExistence(timeout: 25), "The simulator did not display the push")
        let card = notification.coordinate(withNormalizedOffset: CGVector(dx: 0, dy: 0.5))
        card.press(forDuration: 0.05, thenDragTo: card.withOffset(CGVector(dx: 255, dy: 0)))
        if !app.wait(for: .runningForeground, timeout: 3) {
            let open = springboard.buttons["Open"].firstMatch
            if open.exists { open.tap() }
            else if notification.exists { notification.tap() }
        }
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 10), "The notification tap did not foreground the app")
        let groupId = ProcessInfo.processInfo.environment["SECMESSAGE_SIMULATED_PUSH_GROUP_ID"] ?? "1"
        let members = element(app, "group_members_\(groupId)")
        XCTAssertTrue(members.waitForExistence(timeout: 15),
                      "The notification did not open the fixture group")
        members.tap()
        XCTAssertTrue(app.staticTexts["@taskios"].waitForExistence(timeout: 15))
        XCTAssertTrue(app.staticTexts["@taskandroid"].waitForExistence(timeout: 15))
        app.buttons["Back"].tap()
        XCTAssertTrue(members.waitForExistence(timeout: 15),
                      "Back did not return to the group conversation")
    }

    func testFixtureSessionSurvivesRestartAndSearchesBackend() {
        let app = XCUIApplication()
        app.launch()
        let search = element(app, "feed_search")
        if search.waitForExistence(timeout: 5) {
            signOut(app)
        }
        enter("taskios", in: element(app, "login_username"), app: app)
        enter(password, in: element(app, "login_password"), app: app)
        element(app, "login_submit").tap()
        denyNotificationsIfNeeded()
        XCTAssertTrue(search.waitForExistence(timeout: 20), "Sign-in did not reach the shared feed")

        app.terminate()
        app.launch()
        XCTAssertTrue(search.waitForExistence(timeout: 20), "The iOS Keychain session did not restore after restart")
        search.tap()
        enter("taskandroid", in: element(app, "search_query"), app: app)
        if app.buttons["Users"].firstMatch.exists {
            app.buttons["Users"].firstMatch.tap()
        }
        XCTAssertTrue(element(app, "search_user_taskandroid").waitForExistence(timeout: 15),
                      "Search did not find the Android fixture account")

        app.terminate()
        app.launch()
        signOut(app)
    }

    func testSignupConfirmsBackupAndOpensFeed() {
        let app = XCUIApplication()
        app.launch()
        if element(app, "feed_search").waitForExistence(timeout: 3) {
            signOut(app)
        }
        let signup = element(app, "login_signup")
        XCTAssertTrue(signup.waitForExistence(timeout: 10))
        signup.tap()
        let username = "iosqa" + UUID().uuidString.prefix(10).lowercased()
        enter(username, in: element(app, "signup_username"), app: app)
        enter(password, in: element(app, "signup_password"), app: app)
        let submit = element(app, "signup_submit")
        XCTAssertTrue(submit.waitForExistence(timeout: 10))
        for _ in 0..<3 where !submit.isHittable {
            let form = element(app, "signup_password")
            form.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.9)).press(
                forDuration: 0.05,
                thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.8, dy: 0.25))
            )
        }
        XCTAssertTrue(submit.isHittable, "Registration submit was obscured by the keyboard")
        submit.tap()
        let acknowledgement = element(app, "backup_acknowledge")
        XCTAssertTrue(acknowledgement.waitForExistence(timeout: 25), "Registration did not stage the key backup")
        acknowledgement.tap()
        element(app, "signup_confirm").tap()
        denyNotificationsIfNeeded()
        XCTAssertTrue(element(app, "feed_search").waitForExistence(timeout: 20))
        publishAndPlayAudio(app)
        app.terminate()
        app.launch()
        signOut(app)
    }

    func testFixtureSendsPrivateAndGroupMessages() throws {
        guard let backup = ProcessInfo.processInfo.environment["SECMESSAGE_QA_BACKUP"] else {
            throw XCTSkip("Set TEST_RUNNER_SECMESSAGE_QA_BACKUP to the disposable taskios key backup")
        }
        let app = XCUIApplication()
        app.launch()
        if element(app, "feed_search").waitForExistence(timeout: 5) { signOut(app) }
        enter("taskios", in: element(app, "login_username"), app: app)
        enter(password, in: element(app, "login_password"), app: app)
        element(app, "login_submit").tap()
        denyNotificationsIfNeeded()
        let messages = app.buttons["Messages"]
        XCTAssertTrue(messages.waitForExistence(timeout: 20))
        messages.tap()
        let contact = app.staticTexts["taskandroid"].firstMatch
        XCTAssertTrue(contact.waitForExistence(timeout: 15))
        contact.tap()
        let unlock = app.buttons["Unlock key"]
        XCTAssertTrue(unlock.waitForExistence(timeout: 15))
        unlock.tap()
        if app.staticTexts["No matching backup found."].waitForExistence(timeout: 5) {
            enter(backup, in: element(app, "private_key_backup"), app: app)
            app.buttons["Import backup"].tap()
        }
        sendAndReadBack(app, prefix: "IOSPrivate")
        app.buttons["Back"].tap()
        let group = app.staticTexts["Mobile QA"].firstMatch
        XCTAssertTrue(group.waitForExistence(timeout: 15))
        group.tap()
        sendAndReadBack(app, prefix: "IOSGroup")
        app.terminate()
        app.launch()
        signOut(app)
    }

    private func sendAndReadBack(_ app: XCUIApplication, prefix: String) {
        let message = prefix + UUID().uuidString.prefix(8)
        enter(message, in: app.textViews.firstMatch, app: app)
        let send = app.buttons["Send"]
        XCTAssertTrue(send.waitForExistence(timeout: 10))
        send.tap()
        let bubble = app.staticTexts[message]
        XCTAssertTrue(bubble.waitForExistence(timeout: 20), "The message did not appear in conversation history")
    }

    private func publishAndPlayAudio(_ app: XCUIApplication) {
        app.buttons["New audio post"].tap()
        let record = app.buttons["Record audio"]
        XCTAssertTrue(record.waitForExistence(timeout: 10))
        record.tap()
        let allow = XCUIApplication(bundleIdentifier: "com.apple.springboard").alerts.buttons["Allow"]
        if allow.waitForExistence(timeout: 3) { allow.tap() }
        let useRecording = app.buttons["Use recording"]
        XCTAssertTrue(useRecording.waitForExistence(timeout: 10), "The audio recorder did not start")
        Thread.sleep(forTimeInterval: 3)
        useRecording.tap()
        let publish = app.buttons["Publish"]
        let enabled = NSPredicate(format: "enabled == true")
        let uploadReady = XCTNSPredicateExpectation(predicate: enabled, object: publish)
        XCTAssertEqual(XCTWaiter.wait(for: [uploadReady], timeout: 15), .completed,
                       "The recorded file did not become ready for upload")
        publish.tap()
        XCTAssertTrue(element(app, "feed_search").waitForExistence(timeout: 30),
                      "Publishing the recorded audio did not return to the feed")
        element(app, "feed_account").tap()
        XCTAssertTrue(element(app, "profile_settings").waitForExistence(timeout: 15))
        let play = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Play voice_")).firstMatch
        for _ in 0..<4 where !play.isHittable { app.swipeUp() }
        XCTAssertTrue(play.isHittable, "The published recording did not appear on the profile")
        let pause = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Pause voice_")).firstMatch
        play.tap()
        XCTAssertTrue(pause.waitForExistence(timeout: 10), "The published recording did not start playing")
    }

    private func element(_ app: XCUIApplication, _ identifier: String) -> XCUIElement {
        app.descendants(matching: .any)[identifier].firstMatch
    }

    private func enter(_ value: String, in field: XCUIElement, app: XCUIApplication) {
        XCTAssertTrue(field.waitForExistence(timeout: 15))
        field.tap()
        app.typeText(value)
    }

    private func denyNotificationsIfNeeded() {
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        let deny = springboard.alerts.buttons["Don’t Allow"].firstMatch
        if deny.waitForExistence(timeout: 4) {
            deny.tap()
        }
    }

    private func signOut(_ app: XCUIApplication) {
        let account = element(app, "feed_account")
        XCTAssertTrue(account.waitForExistence(timeout: 15))
        account.tap()
        let settings = element(app, "profile_settings")
        XCTAssertTrue(settings.waitForExistence(timeout: 15))
        settings.tap()
        let logout = element(app, "settings_logout")
        for _ in 0..<5 {
            if logout.isHittable && logout.frame.midY < app.frame.maxY - 100 { break }
            app.swipeUp()
        }
        XCTAssertTrue(logout.isHittable, "Log out was not tappable in account settings")
        let username = element(app, "login_username")
        for _ in 0..<2 {
            if !logout.isHittable || !logout.isEnabled { break }
            logout.coordinate(withNormalizedOffset: CGVector(dx: 0.25, dy: 0.5)).tap()
            if username.waitForExistence(timeout: 5) { break }
        }
        if !username.waitForExistence(timeout: 15) {
            let screenshot = XCTAttachment(screenshot: app.screenshot())
            screenshot.lifetime = .keepAlways
            add(screenshot)
            XCTFail("Logout did not return to sign-in.\n\(app.debugDescription)")
            return
        }
        app.terminate()
        app.launch()
        XCTAssertTrue(username.waitForExistence(timeout: 20), "Logout did not persist after restart")
    }
}
