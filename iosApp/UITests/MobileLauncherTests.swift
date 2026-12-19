import CoreGraphics
import XCTest

final class MobileLauncherTests: XCTestCase {
    private let password = "Disposable123!"

    override func setUp() {
        continueAfterFailure = false
    }

    func testFreshInstallReachesLogin() {
        let app = XCUIApplication()
        app.launch()
        openLogin(app)
        XCTAssertTrue(element(app, "login_submit").waitForExistence(timeout: 10))
    }

    func testSimulatedPushOpensGroupFromBackground() throws {
        try XCTSkipUnless(ProcessInfo.processInfo.environment["SECMESSAGE_SIMULATED_PUSH"] == "1",
                          "Run with an external simctl push sender")
        let app = XCUIApplication()
        app.launch()
        let search = element(app, "feed_search")
        if !search.waitForExistence(timeout: 5) {
            openLogin(app)
            enter("taskios", in: element(app, "login_username"), app: app)
            enter(password, in: element(app, "login_password"), app: app)
            element(app, "login_submit").tap()
            approvePhoneIfAsked(app)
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

    func testFixtureCreatesTextPostFromSharedEditor() {
        let app = XCUIApplication()
        app.launch()
        let feed = element(app, "feed_search")
        if !feed.waitForExistence(timeout: 5) {
            openLogin(app)
            enter("taskios", in: element(app, "login_username"), app: app)
            enter(password, in: element(app, "login_password"), app: app)
            element(app, "login_submit").tap()
            denyNotificationsIfNeeded()
            approvePhoneIfAsked(app)
        }
        XCTAssertTrue(feed.waitForExistence(timeout: 20))
        element(app, "feed_create").tap()
        let textOption = element(app, "post_options_text")
        XCTAssertTrue(textOption.waitForExistence(timeout: 10))
        textOption.tap()
        let text = "Mobile parity post " + UUID().uuidString.prefix(8)
        let pattern = String(repeating: "MMMMM  IIIII  WWWWW  ", count: 6)
        enter(text + " " + pattern, in: element(app, "post_draft"), app: app)
        element(app, "post_submit").tap()
        XCTAssertTrue(feed.waitForExistence(timeout: 20))
        let account = element(app, "feed_account")
        let profile = element(app, "profile_list")
        account.tap()
        if !profile.waitForExistence(timeout: 3) { account.tap() }
        XCTAssertTrue(profile.waitForExistence(timeout: 10))
        let created = app.buttons.matching(NSPredicate(
            format: "identifier BEGINSWITH %@ AND label CONTAINS %@", "glass_post_", String(text)
        )).firstMatch
        for _ in 0..<4 where !created.waitForExistence(timeout: 2) { profile.swipeUp() }
        XCTAssertTrue(created.exists)
        let share = app.buttons["Share post"].firstMatch
        let upvote = app.buttons["Upvote"].firstMatch
        XCTAssertTrue(share.waitForExistence(timeout: 5))
        XCTAssertTrue(upvote.exists)
        XCTAssertEqual(share.frame.maxX, created.frame.maxX - 17, accuracy: 3)
        XCTAssertEqual(upvote.frame.minX, created.frame.minX + 17, accuracy: 3)
        let postId = String(created.identifier.dropFirst("glass_post_".count))
        let more = element(app, "glass_post_more_" + postId)
        XCTAssertTrue(more.waitForExistence(timeout: 5))
        for _ in 0..<3 where !more.isHittable { profile.swipeUp() }
        addSettingsScreenshot(app, named: "post-before-glass-menu")
        more.tap()
        let menu = element(app, "glass_post_menu")
        XCTAssertTrue(menu.waitForExistence(timeout: 5))
        XCTAssertTrue(menu.buttons["Edit"].firstMatch.exists)
        XCTAssertTrue(menu.buttons["Delete"].firstMatch.exists)
        XCTAssertFalse(menu.buttons["Report"].firstMatch.exists)
        addSettingsScreenshot(app, named: "glass-post-menu")
        created.coordinate(withNormalizedOffset: CGVector(dx: 0.03, dy: 0.35)).tap()
        XCTAssertTrue(menu.waitForNonExistence(timeout: 5))
        XCTAssertTrue(more.waitForExistence(timeout: 5))
        more.tap()
        let edit = menu.buttons["Edit"].firstMatch
        let editEnabled = XCTNSPredicateExpectation(predicate: NSPredicate(format: "enabled == true"), object: edit)
        XCTAssertEqual(XCTWaiter.wait(for: [editEnabled], timeout: 5), .completed)
        edit.tap()
        XCTAssertTrue(menu.waitForNonExistence(timeout: 5))
        XCTAssertTrue(element(app, "post_draft").waitForExistence(timeout: 10))
    }

    func testFixtureThreadGlassRetainsComposeGestures() {
        let app = XCUIApplication()
        app.launch()
        let account = element(app, "feed_account")
        if !account.waitForExistence(timeout: 5) {
            openLogin(app)
            enter("taskios", in: element(app, "login_username"), app: app)
            enter(password, in: element(app, "login_password"), app: app)
            element(app, "login_submit").tap()
            denyNotificationsIfNeeded()
            approvePhoneIfAsked(app)
        }
        XCTAssertTrue(account.waitForExistence(timeout: 20))
        let following = element(app, "feed_mode_followers")
        let mixed = element(app, "feed_mode_mixed")
        let music = element(app, "feed_mode_music")
        XCTAssertTrue(following.waitForExistence(timeout: 10))
        following.tap()
        XCTAssertTrue(following.isSelected)
        following.press(forDuration: 0.1, thenDragTo: music)
        XCTAssertTrue(music.isSelected)
        mixed.tap()
        XCTAssertTrue(mixed.isSelected)
        addSettingsScreenshot(app, named: "thread-glass-at-rest")
        app.swipeUp()
        addSettingsScreenshot(app, named: "thread-glass-after-scroll")
        let create = element(app, "feed_create")
        XCTAssertTrue(create.isHittable)
        create.tap()
        XCTAssertTrue(element(app, "post_options_music").waitForExistence(timeout: 10))
    }

    func testFixtureActivityNotificationsUsesGlassToolbarAndFullHeightList() {
        let app = XCUIApplication()
        app.launch()
        let account = element(app, "feed_account")
        if !account.waitForExistence(timeout: 5) {
            openLogin(app)
            enter("taskios", in: element(app, "login_username"), app: app)
            enter(password, in: element(app, "login_password"), app: app)
            element(app, "login_submit").tap()
            denyNotificationsIfNeeded()
            approvePhoneIfAsked(app)
        }
        XCTAssertTrue(account.waitForExistence(timeout: 20))
        element(app, "feed_notifications").tap()

        let list = element(app, "activity_notifications_list")
        let largeTitle = element(app, "activity_notifications_large_title")
        let back = app.buttons["Back"].firstMatch
        XCTAssertTrue(list.waitForExistence(timeout: 10))
        XCTAssertTrue(largeTitle.isHittable)
        XCTAssertEqual(list.frame.maxY, app.frame.maxY, accuracy: 1)
        XCTAssertGreaterThan(largeTitle.frame.midY, back.frame.maxY)
        XCTAssertFalse(app.buttons["Refresh"].firstMatch.exists)
        let pullStart = list.coordinate(withNormalizedOffset: CGVector(dx: 0.82, dy: 0.45))
        let pullEnd = list.coordinate(withNormalizedOffset: CGVector(dx: 0.82, dy: 0.8))
        pullStart.press(forDuration: 0.05, thenDragTo: pullEnd)
        XCTAssertTrue(largeTitle.isHittable)
        addSettingsScreenshot(app, named: "liquid-glass-activity-notifications")

        back.press(forDuration: 0.75)
        let history = element(app, "settings_back_history")
        XCTAssertTrue(history.waitForExistence(timeout: 5))
        history.buttons["Feed"].tap()
        XCTAssertTrue(account.waitForExistence(timeout: 10))
    }

    func testFixtureOpensLiquidGlassProfiles() {
        let app = XCUIApplication()
        app.launch()
        let account = element(app, "feed_account")
        if !account.waitForExistence(timeout: 5) {
            openLogin(app)
            enter("taskios", in: element(app, "login_username"), app: app)
            enter(password, in: element(app, "login_password"), app: app)
            element(app, "login_submit").tap()
            denyNotificationsIfNeeded()
            approvePhoneIfAsked(app)
        }
        XCTAssertTrue(account.waitForExistence(timeout: 20))
        account.tap()

        let list = element(app, "profile_list")
        let identity = element(app, "profile_expanded_title")
        let settings = element(app, "profile_settings")
        let back = app.buttons["Back"].firstMatch
        XCTAssertTrue(identity.waitForExistence(timeout: 10))
        XCTAssertEqual(list.frame.maxY, app.frame.maxY, accuracy: 1)
        XCTAssertTrue(settings.isHittable)
        XCTAssertTrue(back.isHittable)
        XCTAssertGreaterThan(identity.frame.midY, back.frame.maxY)
        XCTAssertFalse(element(app, "profile_compact_title").exists)

        for action in ["profile_edit", "profile_referral", "profile_followers", "profile_following"] {
            let button = element(app, action)
            XCTAssertTrue(button.waitForExistence(timeout: 10))
            button.tap()
            XCTAssertTrue(list.waitForNonExistence(timeout: 10))
            if action == "profile_followers" || action == "profile_following" {
                let followList = element(app, "profile_follow_list")
                let expandedTitle = element(app, "follow_list_large_title")
                let count = element(app, "follow_list_count")
                XCTAssertTrue(followList.waitForExistence(timeout: 10))
                XCTAssertEqual(followList.frame.maxY, app.frame.maxY, accuracy: 1)
                XCTAssertTrue(expandedTitle.isHittable)
                XCTAssertTrue(count.isHittable)
                XCTAssertFalse(app.buttons["Refresh"].firstMatch.exists)
                let pullStart = followList.coordinate(withNormalizedOffset: CGVector(dx: 0.82, dy: 0.45))
                let pullEnd = followList.coordinate(withNormalizedOffset: CGVector(dx: 0.82, dy: 0.8))
                pullStart.press(forDuration: 0.05, thenDragTo: pullEnd)
                XCTAssertTrue(count.waitForExistence(timeout: 10))
                addSettingsScreenshot(app, named: action == "profile_followers" ? "glass-followers" : "glass-following")
            }
            XCTAssertTrue(back.waitForExistence(timeout: 10))
            if action == "profile_following" {
                back.press(forDuration: 0.75)
                let history = element(app, "settings_back_history")
                XCTAssertTrue(history.waitForExistence(timeout: 5))
                let profileHistory = history.buttons.matching(NSPredicate(
                    format: "label == %@ OR label BEGINSWITH %@", "Profile", "@"
                )).firstMatch
                XCTAssertTrue(profileHistory.waitForExistence(timeout: 5))
                profileHistory.tap()
            } else {
                back.tap()
            }
            XCTAssertTrue(list.waitForExistence(timeout: 10))
        }
        let firstPost = element(app, "profile_create_first_post")
        if firstPost.exists {
            for _ in 0..<3 where !firstPost.isHittable { app.swipeUp() }
            firstPost.tap()
            let postOptions = settingsLabel(app, "Choose post type")
            XCTAssertTrue(postOptions.waitForExistence(timeout: 8))
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.1)).tap()
            XCTAssertTrue(postOptions.waitForNonExistence(timeout: 5))
            for _ in 0..<3 where !element(app, "profile_following").isHittable { app.swipeDown() }
        }
        addSettingsScreenshot(app, named: "liquid-glass-own-profile")
        element(app, "profile_following").tap()
        let user = element(app, "follow_user_testuser5")
        XCTAssertTrue(user.waitForExistence(timeout: 15), "The Following fixture must include testuser5")
        XCTAssertTrue(element(app, "follow_action_testuser5").isHittable)
        user.tap()
        XCTAssertTrue(element(app, "profile_follow").waitForExistence(timeout: 10))
        XCTAssertTrue(element(app, "profile_report").isHittable)
        XCTAssertFalse(settings.exists)
        XCTAssertFalse(element(app, "profile_edit").exists)
        addSettingsScreenshot(app, named: "liquid-glass-visitor-profile")
        let compactTitle = element(app, "profile_compact_title")
        for _ in 0..<3 where !compactTitle.exists { app.swipeUp() }
        if !identity.isHittable { XCTAssertTrue(compactTitle.waitForExistence(timeout: 5)) }
        for _ in 0..<3 where compactTitle.exists { app.swipeDown() }
        XCTAssertTrue(compactTitle.waitForNonExistence(timeout: 5))
        let visitorFollowers = element(app, "profile_followers")
        for _ in 0..<3 where !visitorFollowers.isHittable { app.swipeUp() }
        visitorFollowers.tap()
        XCTAssertTrue(element(app, "profile_follow_list").waitForExistence(timeout: 10))
        XCTAssertTrue(element(app, "follow_list_large_title").isHittable)
        XCTAssertFalse(app.buttons["Refresh"].firstMatch.exists)
        XCTAssertFalse(app.buttons["Remove follower"].firstMatch.exists)
        XCTAssertFalse(app.buttons["Unfollow"].firstMatch.exists)
    }

    func testFixtureSavesProfilePhotoAndVideo() throws {
        try XCTSkipUnless(ProcessInfo.processInfo.environment["SECMESSAGE_QA_EDIT_PROFILE_MEDIA"] == "1",
                          "Run with disposable profile media in the simulator Files app")
        let app = XCUIApplication()
        app.launch()
        let account = element(app, "feed_account")
        XCTAssertTrue(account.waitForExistence(timeout: 20))
        account.tap()
        let qaHandle = app.staticTexts.matching(NSPredicate(format: "label MATCHES %@", "@(?:iosqa[a-z0-9]+|taskios)")).firstMatch
        try XCTSkipUnless(qaHandle.waitForExistence(timeout: 10), "Sign in with a disposable iOS QA account")

        let edit = element(app, "profile_edit")
        let photo = element(app, "edit_profile_photo_picker")
        let video = element(app, "edit_profile_video_picker")
        let save = app.buttons["Save"].firstMatch
        let photoName = "secmessage-ios-qa-image"
        let videoName = "secmessage-ios-qa-profile-short"

        func select(_ picker: XCUIElement, _ name: String) {
            for _ in 0..<3 where !picker.isHittable { app.swipeUp() }
            XCTAssertTrue(picker.isHittable)
            picker.tap()
            pickFixtureFile(name, in: app)
            let selected = app.descendants(matching: .any)
                .matching(NSPredicate(format: "label CONTAINS %@", name)).firstMatch
            XCTAssertTrue(selected.waitForExistence(timeout: 12))
        }

        let selections = [[(photo, photoName)], [(video, videoName)], [(photo, photoName), (video, videoName)]]
        for (index, selection) in selections.enumerated() {
            XCTAssertTrue(edit.waitForExistence(timeout: 15))
            edit.tap()
            for (picker, name) in selection { select(picker, name) }
            if index == 0 {
                video.tap()
                pickFixtureFile("secmessage-ios-qa-video", in: app)
                let durationError = app.descendants(matching: .any).matching(NSPredicate(
                    format: "label CONTAINS %@", "Choose a profile video that is 5 seconds or shorter."
                )).firstMatch
                XCTAssertTrue(durationError.waitForExistence(timeout: 10))
                let draftPhoto = app.descendants(matching: .any)
                    .matching(NSPredicate(format: "label CONTAINS %@", photoName)).firstMatch
                XCTAssertTrue(draftPhoto.exists)
            }
            XCTAssertTrue(save.isEnabled)
            save.tap()
            let saved = edit.waitForExistence(timeout: 25)
            XCTAssertTrue(saved, element(app, "edit_profile_save_error").debugDescription)
            if !saved { return }
        }
        edit.tap()
        XCTAssertTrue(settingsLabel(app, "Change image").waitForExistence(timeout: 10))
        XCTAssertTrue(settingsLabel(app, "Change video").waitForExistence(timeout: 10))
    }

    func testFixtureOpensMobileSettingsDestinations() {
        let app = XCUIApplication()
        let previewRim = ProcessInfo.processInfo.environment["SECMESSAGE_QA_GLASS_RIM"]
        app.launchEnvironment["DINO_GLASS_RIM"] = previewRim
        app.launch()
        let account = element(app, "feed_account")
        if !account.waitForExistence(timeout: 5) {
            openLogin(app)
            enter("taskios", in: element(app, "login_username"), app: app)
            enter(password, in: element(app, "login_password"), app: app)
            element(app, "login_submit").tap()
            denyNotificationsIfNeeded()
            approvePhoneIfAsked(app)
        }
        XCTAssertTrue(account.waitForExistence(timeout: 20))
        let settings = element(app, "profile_settings")
        account.tap()
        if !settings.waitForExistence(timeout: 3), account.isHittable { account.tap() }
        XCTAssertTrue(settings.waitForExistence(timeout: 15))
        settings.tap()

        let language = element(app, "settings_language")
        XCTAssertTrue(language.waitForExistence(timeout: 10))
        let title = settingsLabel(app, "Settings")
        if !title.exists { language.tap() }
        XCTAssertTrue(title.waitForExistence(timeout: 10))
        if previewRim != nil {
            captureSettingsToolbar(app)
            return
        }

        language.tap()
        XCTAssertTrue(settingsLabel(app, "تنظیمات").waitForExistence(timeout: 10))
        assertExpandedSettingsTitle(app)
        language.tap()
        XCTAssertTrue(title.waitForExistence(timeout: 10))
        assertExpandedSettingsTitle(app)
        exerciseSettingsTitleScroll(app)

        let media = element(app, "settings_media_submissions")
        XCTAssertTrue(media.isHittable)
        media.tap()
        let close = app.buttons["Close"].firstMatch
        XCTAssertTrue(close.waitForExistence(timeout: 10))
        let sheet = element(app, "settings_sheet")
        XCTAssertTrue(sheet.waitForExistence(timeout: 5))
        addSettingsScreenshot(app, named: "glasmio-media-sheet")
        close.tap()
        XCTAssertTrue(sheet.waitForNonExistence(timeout: 5))

        let blockList = element(app, "settings_block_list")
        XCTAssertTrue(blockList.isHittable)
        blockList.tap()
        let refresh = app.buttons["Refresh"].firstMatch
        XCTAssertTrue(refresh.waitForExistence(timeout: 10))
        assertExpandedSettingsTitle(app)
        addSettingsScreenshot(app, named: "glasmio-block-list")
        refresh.tap()
        app.buttons["Back"].firstMatch.press(forDuration: 0.75)
        let blockHistory = element(app, "settings_back_history")
        XCTAssertTrue(blockHistory.waitForExistence(timeout: 5))
        addSettingsScreenshot(app, named: "block-list-back-history")
        blockHistory.buttons["Settings"].firstMatch.tap()

        let encryption = element(app, "settings_encryption")
        XCTAssertTrue(encryption.waitForExistence(timeout: 10))
        encryption.tap()
        let closeEncryption = app.buttons.matching(NSPredicate(format: "label IN %@", ["Dismiss", "Not now"])).firstMatch
        XCTAssertTrue(closeEncryption.waitForExistence(timeout: 10))
        XCTAssertTrue(element(app, "settings_alert").exists)
        addSettingsScreenshot(app, named: "glasmio-encryption-alert")
        closeEncryption.tap()

        tapSettingsRow(app, identifier: "settings_about")
        let aboutRefresh = app.buttons["Refresh"].firstMatch
        XCTAssertTrue(aboutRefresh.waitForExistence(timeout: 10))
        aboutRefresh.tap()
        assertExpandedSettingsTitle(app)
        addSettingsScreenshot(app, named: "glasmio-about")
        app.buttons["Back"].firstMatch.press(forDuration: 0.75)
        let aboutHistory = element(app, "settings_back_history")
        XCTAssertTrue(aboutHistory.waitForExistence(timeout: 5))
        addSettingsScreenshot(app, named: "about-back-history")
        aboutHistory.buttons["Settings"].firstMatch.tap()

        let confirmation = settingsLabel(app, "Delete account?")
        tapSettingsRow(app, identifier: "settings_delete_account")
        if !confirmation.waitForExistence(timeout: 2) {
            // A tap immediately after a swipe can stop list deceleration.
            tapSettingsRow(app, identifier: "settings_delete_account")
        }
        XCTAssertTrue(confirmation.waitForExistence(timeout: 10))
        XCTAssertTrue(element(app, "settings_alert").exists)
        addSettingsScreenshot(app, named: "glasmio-delete-alert")
        app.buttons["Cancel"].firstMatch.tap()
        XCTAssertTrue(element(app, "settings_logout").waitForExistence(timeout: 10))

        if ProcessInfo.processInfo.environment["SECMESSAGE_QA_SETTINGS_PREVIEW"] == "1" {
            captureSettingsToolbar(app)
        }
        app.buttons["Back"].firstMatch.tap()
        XCTAssertTrue(settings.waitForExistence(timeout: 10))

        settings.tap()
        if !language.waitForExistence(timeout: 3), settings.isHittable { settings.tap() }
        XCTAssertTrue(language.waitForExistence(timeout: 10))
        let back = app.buttons["Back"].firstMatch
        XCTAssertTrue(back.waitForExistence(timeout: 10))
        back.press(forDuration: 0.75)
        let history = element(app, "settings_back_history")
        XCTAssertTrue(history.waitForExistence(timeout: 5))
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.85)).tap()
        XCTAssertTrue(history.waitForNonExistence(timeout: 5))
        XCTAssertTrue(back.exists)

        back.press(forDuration: 0.75)
        XCTAssertTrue(history.waitForExistence(timeout: 5))
        let feedHistoryItem = history.buttons["Feed"].firstMatch
        XCTAssertTrue(feedHistoryItem.waitForExistence(timeout: 5))
        addSettingsScreenshot(app, named: "settings-back-history")
        feedHistoryItem.tap()
        XCTAssertTrue(history.waitForNonExistence(timeout: 5))
        XCTAssertTrue(language.waitForNonExistence(timeout: 5))
        XCTAssertTrue(account.waitForExistence(timeout: 15))
        XCTAssertFalse(settings.exists)

        account.tap()
        if !settings.waitForExistence(timeout: 3), account.isHittable { account.tap() }
        XCTAssertTrue(settings.waitForExistence(timeout: 10))
        settings.tap()
        XCTAssertTrue(language.waitForExistence(timeout: 10))
        XCTAssertTrue(back.waitForExistence(timeout: 10))
        back.press(forDuration: 0.75)
        XCTAssertTrue(feedHistoryItem.waitForExistence(timeout: 5))
        let feedFrame = feedHistoryItem.frame
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.85)).tap()
        XCTAssertTrue(history.waitForNonExistence(timeout: 5))

        let origin = app.coordinate(withNormalizedOffset: .zero)
        let feedPosition = origin.withOffset(CGVector(dx: feedFrame.midX - app.frame.minX, dy: feedFrame.midY - app.frame.minY))
        back.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            .press(forDuration: 0.9, thenDragTo: feedPosition, withVelocity: .slow, thenHoldForDuration: 0.2)
        XCTAssertTrue(account.waitForExistence(timeout: 15))
        XCTAssertFalse(settings.exists)
    }

    func testFixtureSettingsDialogWithReduceTransparency() {
        continueAfterFailure = true
        let preferences = XCUIApplication(bundleIdentifier: "com.apple.Preferences")
        let toggle = preferences.switches["Reduce Transparency"].firstMatch
        let switchControl = toggle.coordinate(withNormalizedOffset: CGVector(dx: 0.94, dy: 0.5))

        func openTransparencySettings() {
            preferences.launch()
            if !toggle.exists {
                let accessibility = preferences.staticTexts["Accessibility"].firstMatch
                for _ in 0..<4 where !accessibility.isHittable { preferences.swipeUp() }
                XCTAssertTrue(accessibility.isHittable)
                accessibility.tap()
                preferences.staticTexts["Display & Text Size"].firstMatch.tap()
            }
            for _ in 0..<4 where !toggle.isHittable { preferences.swipeUp() }
            XCTAssertTrue(toggle.isHittable)
        }

        func waitForTransparencyValue(_ value: String) {
            let expectation = XCTNSPredicateExpectation(predicate: NSPredicate(format: "value == %@", value), object: toggle)
            XCTAssertEqual(XCTWaiter.wait(for: [expectation], timeout: 4), .completed)
        }

        openTransparencySettings()
        let originallyDisabled = toggle.value as? String == "0"
        defer {
            if originallyDisabled {
                openTransparencySettings()
                if toggle.value as? String == "1" { switchControl.tap() }
                waitForTransparencyValue("0")
            }
            preferences.terminate()
        }
        if originallyDisabled { switchControl.tap() }
        waitForTransparencyValue("1")
        preferences.terminate()

        let app = XCUIApplication()
        app.launch()
        let account = element(app, "feed_account")
        XCTAssertTrue(account.waitForExistence(timeout: 20))
        account.tap()
        let settings = element(app, "profile_settings")
        if !settings.waitForExistence(timeout: 3), account.isHittable { account.tap() }
        XCTAssertTrue(settings.waitForExistence(timeout: 15))
        settings.tap()
        let language = element(app, "settings_language")
        XCTAssertTrue(language.waitForExistence(timeout: 10))
        if !settingsLabel(app, "Settings").exists { language.tap() }
        let confirmation = settingsLabel(app, "Delete account?")
        tapSettingsRow(app, identifier: "settings_delete_account")
        if !confirmation.waitForExistence(timeout: 2) {
            tapSettingsRow(app, identifier: "settings_delete_account")
        }
        XCTAssertTrue(confirmation.waitForExistence(timeout: 10))
        XCTAssertTrue(element(app, "settings_alert").exists)
        addSettingsScreenshot(app, named: "glasmio-delete-alert-opaque")
        app.buttons["Cancel"].firstMatch.tap()
        XCTAssertTrue(confirmation.waitForNonExistence(timeout: 5))
    }

    private func assertExpandedSettingsTitle(_ app: XCUIApplication) {
        let title = element(app, "settings_large_title")
        let back = app.buttons.matching(NSPredicate(format: "label IN %@", ["Back", "بازگشت"])).firstMatch
        XCTAssertTrue(title.waitForExistence(timeout: 5))
        XCTAssertTrue(back.exists)
        XCTAssertGreaterThan(title.frame.midY, back.frame.midY)
        XCTAssertFalse(element(app, "settings_toolbar_title").exists)
    }

    private func exerciseSettingsTitleScroll(_ app: XCUIApplication) {
        let back = app.buttons["Back"].firstMatch
        let backY = back.frame.midY
        app.swipeUp(velocity: .slow)
        assertCenteredSettingsTitle(app)
        XCTAssertFalse(element(app, "settings_large_title").exists)
        XCTAssertEqual(back.frame.midY, backY, accuracy: 1)
        app.swipeDown(velocity: .fast)
        for _ in 0..<4 where !element(app, "settings_large_title").exists {
            app.swipeDown(velocity: .fast)
        }
        assertExpandedSettingsTitle(app)
    }

    private func assertCenteredSettingsTitle(_ app: XCUIApplication) {
        let title = element(app, "settings_toolbar_title")
        XCTAssertTrue(title.waitForExistence(timeout: 5))
        XCTAssertEqual(title.frame.midX, app.frame.midX, accuracy: 3)
        XCTAssertGreaterThan(title.frame.minY, app.frame.minY + 24)
    }

    private func captureSettingsToolbar(_ app: XCUIApplication) {
        for _ in 0..<4 where !element(app, "settings_large_title").exists {
            app.swipeDown(velocity: .fast)
        }
        assertExpandedSettingsTitle(app)
        addSettingsScreenshot(app, named: "settings-top")

        app.swipeUp(velocity: .fast)
        assertCenteredSettingsTitle(app)
        XCTAssertFalse(element(app, "settings_large_title").exists)
        addSettingsScreenshot(app, named: "settings-scrolled")
    }

    private func addSettingsScreenshot(_ app: XCUIApplication, named name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    private func tapSettingsRow(_ app: XCUIApplication, identifier: String) {
        let row = element(app, identifier)
        for _ in 0..<4 where !row.isHittable { app.swipeUp() }
        XCTAssertTrue(row.isHittable, "Could not reach Settings row \(identifier)")
        row.tap()
    }

    private func settingsLabel(_ app: XCUIApplication, _ label: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", label)).firstMatch
    }

    func testFixtureSessionSurvivesRestartAndSearchesBackend() {
        let app = XCUIApplication()
        app.launch()
        let search = element(app, "feed_search")
        if search.waitForExistence(timeout: 5) {
            signOut(app)
        }
        openLogin(app)
        enter("taskios", in: element(app, "login_username"), app: app)
        enter(password, in: element(app, "login_password"), app: app)
        element(app, "login_submit").tap()
        denyNotificationsIfNeeded()
        approvePhoneIfAsked(app)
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

    func testSignupSetsUpEncryptionAndOpensFeed() {
        let app = XCUIApplication()
        app.launch()
        _ = openNewRegistration(app, replaceUsername: true)
        submitRegistration(app)
        denyNotificationsIfNeeded()
        XCTAssertTrue(element(app, "feed_search").waitForExistence(timeout: 25))
        XCTAssertFalse(element(app, "signup_copy_backup").exists)
        app.terminate()
        app.launch()
        XCTAssertTrue(element(app, "feed_search").waitForExistence(timeout: 20))
        signOut(app)
    }

    func testSignupShowsPasswordAndReferralErrors() {
        let app = XCUIApplication()
        app.launch()
        _ = openNewRegistration(app, replaceUsername: true)

        submitRegistration(app, password: "LettersOnly")
        let passwordError = app.staticTexts["Password must include at least one number."]
        XCTAssertTrue(passwordError.waitForExistence(timeout: 10))

        let referral = element(app, "signup_referral")
        enter("BAD!", in: referral, app: app)
        XCTAssertFalse(passwordError.exists)
        submitRegistration(app, password: "7")
        let referralError = app.staticTexts["Referral code must contain 6 to 16 English letters or numbers"]
        XCTAssertTrue(referralError.waitForExistence(timeout: 10))
    }

    func testRegistrationReusesDraftAfterLostStartResponse() throws {
        guard let fixture = ProcessInfo.processInfo.environment["SECMESSAGE_QA_AUTH_FAULT_URL"] else {
            throw XCTSkip("Enable the disposable registration connection faults")
        }
        let app = XCUIApplication()
        app.launch()
        let username = openNewRegistration(app, replaceUsername: true)
        try registrationFixture("arm-start-loss", username: username, baseURL: fixture)
        submitRegistration(app)
        let failure = app.staticTexts["Registration could not be completed. Verify the details and retry."]
        XCTAssertTrue(failure.waitForExistence(timeout: 25))
        try registrationFixture("release", username: username, baseURL: fixture)

        app.terminate()
        app.launch()
        XCTAssertTrue(element(app, "signup_username").waitForExistence(timeout: 15))
        submitRegistration(app)
        denyNotificationsIfNeeded()
        XCTAssertTrue(element(app, "feed_search").waitForExistence(timeout: 25))
        XCTAssertFalse(element(app, "signup_copy_backup").exists)
        try registrationFixture("verified-registration", username: username, baseURL: fixture)
        signOut(app)
    }

    func testPhoneSwitchCanBeDeclinedThenConfirmedFromChat() throws {
        guard let username = ProcessInfo.processInfo.environment["SECMESSAGE_QA_SWITCH_ACCOUNT"] else {
            throw XCTSkip("Set up a disposable account whose key is absent from this simulator")
        }
        let app = XCUIApplication()
        app.launch()
        if element(app, "feed_search").waitForExistence(timeout: 5) { signOut(app) }
        else { openLogin(app) }
        enter(username, in: element(app, "login_username"), app: app)
        enter(password, in: element(app, "login_password"), app: app)
        element(app, "login_submit").tap()
        denyNotificationsIfNeeded()
        let usePhone = element(app, "phone_switch_confirm")
        XCTAssertTrue(usePhone.waitForExistence(timeout: 15))
        XCTAssertFalse(element(app, "private_key_backup").exists)
        app.buttons["Not now"].tap()

        func openContact() {
            let messages = element(app, "feed_messages")
            XCTAssertTrue(messages.waitForExistence(timeout: 20))
            messages.tap()
            let contact = app.staticTexts["taskandroid"].firstMatch
            XCTAssertTrue(contact.waitForExistence(timeout: 15))
            contact.tap()
        }
        openContact()
        let draft = element(app, "conversation_draft")
        XCTAssertFalse(draft.exists)
        let switchInChat = element(app, "encrypted_messaging_use_phone")
        XCTAssertTrue(switchInChat.waitForExistence(timeout: 10))
        switchInChat.tap()
        let pass = element(app, "phone_switch_password")
        enter("Incorrect123!", in: pass, app: app)
        usePhone.tap()
        let failure = app.staticTexts["Could not set up encrypted messaging. Check your password or connection and try again."]
        XCTAssertTrue(failure.waitForExistence(timeout: 15))
        let rotationFault = ProcessInfo.processInfo.environment["SECMESSAGE_QA_ROTATE_FAULT_URL"]
        if let rotationFault {
            try registrationFixture("arm-rotate-loss", username: username, baseURL: rotationFault)
        }
        enter(password, in: pass, app: app)
        usePhone.tap()
        if let rotationFault {
            XCTAssertTrue(failure.waitForExistence(timeout: 20))
            try registrationFixture("release", username: username, baseURL: rotationFault)
            app.terminate()
            app.launch()
            openContact()
            try registrationFixture("observed-rotate-loss", username: username, baseURL: rotationFault)
        }
        XCTAssertTrue(draft.waitForExistence(timeout: 20))
    }

    private func openNewRegistration(_ app: XCUIApplication, replaceUsername: Bool = false) -> String {
        if element(app, "feed_search").waitForExistence(timeout: 3) {
            signOut(app)
        }
        chooseEnglishIfNeeded(app)
        if app.buttons["Switch to English"].exists {
            app.buttons["Switch to English"].tap()
        }
        let backToRegister = element(app, "signup_back")
        if backToRegister.exists {
            backToRegister.tap()
        }
        if !element(app, "signup_username").waitForExistence(timeout: 5) {
            let signup = element(app, "login_signup")
            XCTAssertTrue(signup.waitForExistence(timeout: 5))
            signup.tap()
        }
        let username = "iosqa" + UUID().uuidString.replacingOccurrences(of: "-", with: "").prefix(10).lowercased()
        let field = element(app, "signup_username")
        if replaceUsername {
            field.tap()
            app.typeKey("a", modifierFlags: .command)
            app.typeText(XCUIKeyboardKey.delete.rawValue)
        }
        enter(username, in: field, app: app)
        return username
    }

    private func submitRegistration(_ app: XCUIApplication, password enteredPassword: String? = nil) {
        let form = element(app, "signup_password")
        enter(enteredPassword ?? password, in: form, app: app)
        let submit = element(app, "signup_submit")
        XCTAssertTrue(submit.waitForExistence(timeout: 10))
        for _ in 0..<3 where !submit.isHittable {
            form.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.9)).press(
                forDuration: 0.05,
                thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.8, dy: 0.25))
            )
        }
        XCTAssertTrue(submit.isHittable)
        submit.tap()
    }

    private func registrationFixture(_ operation: String, username: String, baseURL: String) throws {
        let url = try XCTUnwrap(URL(string: "\(baseURL)/\(operation)/\(username)"))
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        let completed = expectation(description: "Registration fixture accepted \(operation)")
        URLSession.shared.dataTask(with: request) { _, response, error in
            XCTAssertNil(error)
            XCTAssertEqual((response as? HTTPURLResponse)?.statusCode, 204)
            completed.fulfill()
        }.resume()
        wait(for: [completed], timeout: 15)
    }

    func testFixtureSendsPrivateAndGroupMessages() throws {
        let app = XCUIApplication()
        app.launch()
        let messages = element(app, "feed_messages")
        let privateOnly = ProcessInfo.processInfo.environment["SECMESSAGE_QA_PRIVATE_ONLY"] == "1"
        let reuseSession = ProcessInfo.processInfo.environment["SECMESSAGE_QA_REUSE_SESSION"] == "1"
        if messages.waitForExistence(timeout: 5), !reuseSession {
            signOut(app)
        }
        if !messages.exists {
            let retry = app.buttons["Retry"].firstMatch
            if retry.exists { retry.tap() }
            if !messages.waitForExistence(timeout: 5) {
                openLogin(app)
                enter("taskios", in: element(app, "login_username"), app: app)
                enter(password, in: element(app, "login_password"), app: app)
                element(app, "login_submit").tap()
                denyNotificationsIfNeeded()
                approvePhoneIfAsked(app)
            }
        }
        XCTAssertTrue(messages.waitForExistence(timeout: 20))
        messages.tap()
        let contact = app.staticTexts["taskandroid"].firstMatch
        XCTAssertTrue(contact.waitForExistence(timeout: 15))
        contact.tap()
        approvePhoneIfAsked(app)
        let received = verifyReceivedFixtureMessage("SECMESSAGE_QA_ANDROID_PRIVATE", in: app)
        if ProcessInfo.processInfo.environment["SECMESSAGE_QA_RECEIVE_VOICE"] == "1" {
            let duration = ProcessInfo.processInfo.environment["SECMESSAGE_QA_ANDROID_VOICE_DURATION"] ?? "0:12"
            verifyConversationVoice(duration, in: app)
        }
        if ProcessInfo.processInfo.environment["SECMESSAGE_QA_RECEIVE_MEDIA"] == "1" {
            let environment = ProcessInfo.processInfo.environment
            verifyConversationMedia(environment["SECMESSAGE_QA_ANDROID_VIDEO"] ?? "secmessage-parity-qa-video.mp4", in: app, video: true)
            verifyConversationMedia(environment["SECMESSAGE_QA_ANDROID_IMAGE"] ?? "secmessage-parity-qa-image.png", in: app)
        }
        if ProcessInfo.processInfo.environment["SECMESSAGE_QA_RECEIVE_ONLY"] == "1" { return }
        if ProcessInfo.processInfo.environment["SECMESSAGE_QA_SEND_MEDIA"] == "1" {
            sendFixtureAttachment("Photo", namePrefix: "secmessage-ios-qa-image", in: app)
            sendFixtureAttachment("Video", namePrefix: "secmessage-ios-qa-video", in: app)
        }
        if ProcessInfo.processInfo.environment["SECMESSAGE_QA_SEND_VOICE"] == "1" {
            sendFixtureVoice(in: app)
        }
        if let received,
           ProcessInfo.processInfo.environment["SECMESSAGE_QA_REPLY_REACT"] == "1" {
            reactAndReply(to: received, app: app, prefix: "IOSPrivateReply")
        } else {
            sendAndReadBack(app, prefix: "IOSPrivate")
        }
        if privateOnly { return }
        app.buttons["Back"].tap()
        let group = app.staticTexts["Mobile QA"].firstMatch
        XCTAssertTrue(group.waitForExistence(timeout: 15))
        group.tap()
        if let received = verifyReceivedFixtureMessage("SECMESSAGE_QA_ANDROID_GROUP", in: app),
           ProcessInfo.processInfo.environment["SECMESSAGE_QA_REPLY_REACT"] == "1" {
            reactAndReply(to: received, app: app, prefix: "IOSGroupReply")
        } else {
            sendAndReadBack(app, prefix: "IOSGroup")
        }
        let members = element(app, "group_members_1")
        XCTAssertTrue(members.waitForExistence(timeout: 15))
        members.tap()
        XCTAssertTrue(app.staticTexts["@taskios"].waitForExistence(timeout: 15))
        XCTAssertTrue(app.staticTexts["@taskandroid"].waitForExistence(timeout: 15))
        app.buttons["Back"].tap()
        XCTAssertTrue(element(app, "conversation_draft").waitForExistence(timeout: 15))
        app.terminate()
        app.launch()
        signOut(app)
    }

    private func sendFixtureVoice(in app: XCUIApplication) {
        let record = app.buttons["Record voice"].firstMatch
        XCTAssertTrue(record.waitForExistence(timeout: 10))
        let playable = app.buttons.matching(identifier: "Play")
        let previousCount = playable.count
        record.tap()
        let microphone = app.alerts.buttons["Allow"].firstMatch
        if microphone.exists { microphone.tap() }
        let sendVoice = app.buttons["Send voice"].firstMatch
        XCTAssertTrue(sendVoice.waitForExistence(timeout: 10))
        Thread.sleep(forTimeInterval: 2)
        sendVoice.tap()
        let newVoice = XCTNSPredicateExpectation(
            predicate: NSPredicate { _, _ in playable.count > previousCount },
            object: nil
        )
        XCTAssertEqual(XCTWaiter.wait(for: [newVoice], timeout: 30), .completed)
    }

    private func verifyConversationMedia(_ name: String, in app: XCUIApplication, video: Bool = false) {
        let candidates = video ? app.staticTexts : app.buttons
        let attachment = candidates.matching(NSPredicate(format: "label == %@", name)).firstMatch
        let upperEdge = app.frame.minY + 110
        let lowerEdge = element(app, "conversation_draft").frame.minY - 20
        for _ in 0..<6 {
            if attachment.isHittable && (upperEdge..<lowerEdge).contains(attachment.frame.midY) { break }
            if attachment.exists && attachment.frame.midY > lowerEdge { app.swipeUp(velocity: .slow) }
            else { app.swipeDown(velocity: .slow) }
        }
        XCTAssertTrue(attachment.isHittable, "The Android attachment \(name) did not render in the iOS conversation")
        let close = element(app, "Close")
        for _ in 0..<2 where !close.exists {
            let frame = attachment.frame
            Thread.sleep(forTimeInterval: 0.6)
            if frame != attachment.frame { Thread.sleep(forTimeInterval: 0.6) }
            attachment.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
            if close.waitForExistence(timeout: 2) { break }
        }
        if !close.waitForExistence(timeout: 6) {
            let screenshot = XCTAttachment(screenshot: app.screenshot())
            screenshot.lifetime = .keepAlways
            add(screenshot)
            XCTFail("The shared media viewer did not open for \(name)")
            return
        }
        if video {
            let playback = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in
                let first = self.videoPixel(in: app.screenshot())
                Thread.sleep(forTimeInterval: 0.4)
                let second = self.videoPixel(in: app.screenshot())
                guard let first, let second else { return false }
                return (0..<3).contains { abs(Int(first[$0]) - Int(second[$0])) > 35 }
            }, object: nil)
            XCTAssertEqual(XCTWaiter.wait(for: [playback], timeout: 12), .completed,
                           "The synthetic color bars did not advance in the shared viewer")
        } else {
            XCTAssertTrue(app.images["Image"].firstMatch.waitForExistence(timeout: 10),
                          "The shared viewer did not decode the received image")
        }
        close.tap()
    }

    private func videoPixel(in screenshot: XCUIScreenshot) -> [UInt8]? {
        guard let image = screenshot.image.cgImage,
              let pixel = image.cropping(to: CGRect(x: image.width / 2, y: image.height / 2, width: 1, height: 1)) else {
            return nil
        }
        var rgba = [UInt8](repeating: 0, count: 4)
        let drawn = rgba.withUnsafeMutableBytes { bytes -> Bool in
            guard let context = CGContext(data: bytes.baseAddress, width: 1, height: 1, bitsPerComponent: 8,
                                          bytesPerRow: 4, space: CGColorSpaceCreateDeviceRGB(),
                                          bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return false }
            context.draw(pixel, in: CGRect(x: 0, y: 0, width: 1, height: 1))
            return true
        }
        guard drawn, let high = rgba.prefix(3).max(), let low = rgba.prefix(3).min(), high - low > 40 else { return nil }
        return rgba
    }

    private func verifyConversationVoice(_ duration: String, in app: XCUIApplication) {
        let row = app.buttons[duration].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 10), "The received voice recording did not load its duration")
        let rowY = row.frame.midY
        row.coordinate(withNormalizedOffset: CGVector(dx: 0.085, dy: 0.42)).tap()
        let pause = app.buttons["Pause"].firstMatch
        let elapsed = app.buttons.matching(NSPredicate(format: "label MATCHES %@", "0:0[1-9]")).firstMatch
        let playback = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in
            pause.exists && elapsed.exists && abs(elapsed.frame.midY - rowY) < 25
        }, object: nil)
        XCTAssertEqual(XCTWaiter.wait(for: [playback], timeout: 5), .completed,
                       "The received voice recording did not advance")
        if pause.isHittable { pause.tap() }
    }

    private func sendFixtureAttachment(_ option: String, namePrefix: String, in app: XCUIApplication) {
        let attach = app.buttons["Attach"].firstMatch
        let ready = NSPredicate(format: "hittable == true")
        XCTAssertEqual(XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: ready, object: attach)], timeout: 20), .completed)
        attach.tap()
        app.staticTexts[option].firstMatch.tap()
        pickFixtureFile(namePrefix, in: app)
        XCTAssertEqual(XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: ready, object: attach)], timeout: 25), .completed,
                       "The Files picker did not return control to the conversation")
        let sent = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", namePrefix)).firstMatch
        XCTAssertTrue(sent.waitForExistence(timeout: 25), "The attachment did not appear in the iOS conversation")
    }

    private func pickFixtureFile(_ namePrefix: String, in app: XCUIApplication) {
        let name = NSPredicate(format: "label BEGINSWITH %@", namePrefix)
        let file = app.staticTexts.matching(name).firstMatch
        if !file.waitForExistence(timeout: 3) {
            let browse = app.buttons["Browse"].firstMatch
            if browse.isHittable { browse.tap() }
            let onMyPhone = app.staticTexts["On My iPhone"].firstMatch
            if onMyPhone.waitForExistence(timeout: 3) { onMyPhone.tap() }
        }
        XCTAssertTrue(file.waitForExistence(timeout: 10), "Could not find the disposable attachment in Files")
        let row = app.cells.containing(.staticText, identifier: file.label).firstMatch
        if row.isHittable { row.tap() } else { file.tap() }
        let open = app.buttons["Open"].firstMatch
        if open.isHittable { open.tap() }
    }

    private func approvePhoneIfAsked(_ app: XCUIApplication) {
        let confirm = element(app, "phone_switch_confirm")
        if confirm.waitForExistence(timeout: 5) { confirm.tap() }
    }

    private func verifyReceivedFixtureMessage(_ environmentKey: String, in app: XCUIApplication) -> XCUIElement? {
        guard let text = ProcessInfo.processInfo.environment[environmentKey] else { return nil }
        let received = app.staticTexts[text].firstMatch
        XCTAssertTrue(received.waitForExistence(timeout: 15),
                      "The shared conversation did not load the message sent by Android")
        return received
    }

    private func reactAndReply(to message: XCUIElement, app: XCUIApplication, prefix: String) {
        message.tap()
        let emoji = element(app, "👍")
        XCTAssertTrue(emoji.waitForExistence(timeout: 8))
        emoji.tap()
        XCTAssertTrue(message.waitForExistence(timeout: 8))
        let senderSide = app.coordinate(withNormalizedOffset: CGVector(
            dx: 0.8,
            dy: (message.frame.midY - app.frame.minY) / app.frame.height
        ))
        message.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            .press(forDuration: 0.05, thenDragTo: senderSide)
        sendAndReadBack(app, prefix: prefix)
    }

    private func sendAndReadBack(_ app: XCUIApplication, prefix: String) {
        let message = prefix + UUID().uuidString.prefix(8)
        enter(message, in: element(app, "conversation_draft"), app: app)
        let send = element(app, "conversation_send")
        XCTAssertTrue(send.waitForExistence(timeout: 10))
        send.tap()
        let bubble = app.staticTexts[message]
        XCTAssertTrue(bubble.waitForExistence(timeout: 20), "The message did not appear in conversation history")
    }

    private func publishAndPlayAudio(_ app: XCUIApplication) {
        let create = element(app, "feed_create")
        XCTAssertTrue(create.isHittable)
        create.tap()
        let music = element(app, "post_options_music")
        XCTAssertTrue(music.waitForExistence(timeout: 10))
        music.tap()
        let record = app.buttons["Record audio"]
        XCTAssertTrue(record.waitForExistence(timeout: 10))
        record.tap()
        let allow = XCUIApplication(bundleIdentifier: "com.apple.springboard").alerts.buttons["Allow"]
        if allow.waitForExistence(timeout: 3) { allow.tap() }
        let useRecording = app.buttons["Use recording"]
        XCTAssertTrue(useRecording.waitForExistence(timeout: 10), "The audio recorder did not start")
        Thread.sleep(forTimeInterval: 3)
        useRecording.tap()
        let publish = element(app, "post_music_submit")
        let enabled = NSPredicate(format: "enabled == true")
        let uploadReady = XCTNSPredicateExpectation(predicate: enabled, object: publish)
        XCTAssertEqual(XCTWaiter.wait(for: [uploadReady], timeout: 15), .completed,
                       "The recorded file did not become ready for upload")
        publish.tap()
        XCTAssertTrue(element(app, "feed_search").waitForExistence(timeout: 30),
                      "Publishing the recorded audio did not return to the feed")
        element(app, "feed_account").tap()
        XCTAssertTrue(element(app, "profile_settings").waitForExistence(timeout: 15))
        let play = element(app, "music_play")
        for _ in 0..<4 where !play.isHittable { app.swipeUp() }
        XCTAssertTrue(play.isHittable, "The published recording did not appear on the profile")
        let pause = app.buttons.matching(NSPredicate(format: "identifier == %@ AND label == %@", "music_play", "Pause")).firstMatch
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

    private func chooseEnglishIfNeeded(_ app: XCUIApplication) {
        let english = app.buttons["English"].firstMatch
        if english.waitForExistence(timeout: 3) { english.tap() }
    }

    private func openLogin(_ app: XCUIApplication) {
        chooseEnglishIfNeeded(app)
        let signIn = element(app, "signup_login")
        if signIn.waitForExistence(timeout: 3) { signIn.tap() }
        XCTAssertTrue(element(app, "login_username").waitForExistence(timeout: 10))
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
        openLogin(app)
    }
}
