const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const { resolve } = require("node:path");
const { test } = require("node:test");
const { runInNewContext } = require("node:vm");

const source = readFileSync(resolve(__dirname,
    "../composeApp/src/wasmJsMain/resources/platform-background.js"), "utf8");

function worker(username = "alice") {
    const handlers = new Map();
    const shown = [];
    const opened = [];
    const clients = [];
    let closed = 0;
    let session = username;
    const scope = "https://example.test/";
    runInNewContext(source, {
        URL,
        AbortSignal,
        fetch: async (url, options) => {
            assert.equal(url, "/api/auth/web-session");
            assert.equal(options.credentials, "same-origin");
            return { ok: true, json: async () => ({ username: session }) };
        },
        self: {
            addEventListener: (type, callback) => handlers.set(type, callback),
            registration: {
                scope,
                showNotification: async (title, options) => shown.push(JSON.parse(JSON.stringify({ title, options }))),
            },
            clients: {
                matchAll: async () => clients,
                openWindow: async url => opened.push(url),
            },
        },
    });
    async function emit(type, event) {
        let completion;
        handlers.get(type)({ ...event, waitUntil: task => { completion = task; } });
        assert.ok(completion);
        await completion;
    }
    return {
        shown, opened, scope, clients,
        setAccount: account => { session = account; },
        push: payload => emit("push", { data: { json: () => payload } }),
        click: async data => {
            const previous = closed;
            await emit("notificationclick", { notification: { data, close: () => { closed += 1; } } });
            assert.equal(closed, previous + 1);
        },
    };
}

test("shows generic text and routes approved notification clicks", async () => {
    const browser = worker();
    for (const [payload, route] of [
        [{ kind: "private", sender: "bob" }, "#chat/bob"],
        [{ kind: "group", groupId: 42 }, "#group/42"],
        [{ kind: "activity" }, "#activity"],
    ]) {
        await browser.push({ ...payload, account: "alice", eventId: "event-1", body: "private text" });
        const notification = browser.shown.at(-1);
        assert.equal(notification.title, "SecMessage");
        assert.equal(notification.options.tag, "secmessage:" + payload.kind + ":event-1");
        assert.equal(notification.options.body, payload.kind === "activity" ?
            "You have new activity." : "You have a new message.");
        assert.deepEqual(notification.options.data, { account: "alice", ...payload });
        await browser.click(notification.options.data);
        assert.equal(browser.opened.at(-1), browser.scope + route);
    }
});

test("ignores malformed routes and notifications for a different account", async () => {
    const browser = worker();
    await browser.push({ account: "alice", kind: "private", sender: "//other.test/" });
    await browser.push({ account: "alice", kind: "group", groupId: 2147483648 });
    await browser.push({ account: "alice", kind: "external", url: "https://other.test/" });
    await browser.push({ account: "bob", kind: "activity" });
    assert.deepEqual(browser.shown, []);
});

test("focuses an existing destination and checks the session again on click", async () => {
    const browser = worker();
    const data = { account: "alice", kind: "activity" };
    let focused = false;
    browser.clients.push({ url: browser.scope + "#activity", focus: async () => { focused = true; } });
    await browser.click(data);
    assert.equal(focused, true);
    assert.deepEqual(browser.opened, []);
    browser.setAccount("bob");
    await browser.click(data);
    assert.deepEqual(browser.opened, [browser.scope]);
});

function launcher({ permission = "granted", configAccount = "alice", providerHangs = false } = {}) {
    const requests = [];
    const order = [];
    const key = Uint8Array.of(4, 8, 15);
    let registered = false;
    let local = null;
    let subscriptions = 0;

    const Notification = {
        permission,
        requestPermission: async () => {
            order.push("permission");
            return permission;
        },
    };
    const window = { Notification, PushManager: {} };
    runInNewContext(source, {
        document: {}, window, Notification, AbortSignal, atob,
        setTimeout: providerHangs ? callback => setTimeout(callback, 0) : setTimeout,
        clearTimeout,
        addEventListener() {},
        navigator: {
            serviceWorker: {
                register: async () => ({
                    pushManager: {
                        getSubscription: async () => local,
                        subscribe: async ({ userVisibleOnly, applicationServerKey }) => {
                            assert.equal(userVisibleOnly, true);
                            assert.deepEqual(Array.from(applicationServerKey), Array.from(key));
                            subscriptions += 1;
                            if (providerHangs) return new Promise(() => {});
                            local = {
                                endpoint: "https://fcm.googleapis.com/wp/fixture",
                                options: { applicationServerKey: key.buffer },
                                toJSON() { return { endpoint: this.endpoint, keys: { auth: "fixture" } }; },
                            };
                            return local;
                        },
                    },
                }),
            },
            locks: {
                request: async (tag, action) => tag === "secmessage-web-push" ? action() : false,
            },
        },
        fetch: async (url, options) => {
            assert.equal(url, "/api/notifications/web-push");
            assert.equal(options.credentials, "same-origin");
            assert.equal(options.headers["X-Dino-Expected-Account"], "alice");
            requests.push(options);
            order.push(options.method);
            if (options.method === "PUT") registered = true;
            if (options.method === "DELETE") registered = false;
            return {
                ok: true,
                json: async () => ({ registered, account: configAccount, publicKey: "BAgP" }),
            };
        },
    });
    return {
        requests, order, subscriptions: () => subscriptions,
        manage: action => window.secMessageManagePush("alice", action),
    };
}

test("browser opt-in requests permission during the click and registers the subscription", async () => {
    const browser = launcher();
    assert.equal(await browser.manage("status"), "disabled");
    assert.equal(await browser.manage("enable"), "enabled");
    assert.deepEqual(browser.order, ["GET", "permission", "GET", "PUT"]);
    assert.equal(browser.subscriptions(), 1);
    assert.deepEqual(JSON.parse(browser.requests.at(-1).body), {
        endpoint: "https://fcm.googleapis.com/wp/fixture", keys: { auth: "fixture" },
    });
    assert.equal(await browser.manage("status"), "enabled");
    assert.equal(await browser.manage("disable"), "disabled");
    assert.equal(browser.requests.at(-1).method, "DELETE");
    assert.equal(await browser.manage("status"), "disabled");
    assert.equal(await browser.manage("enable"), "enabled");
    assert.equal(browser.subscriptions(), 1);
});

test("denied permission and a changed account do not register a subscription", async () => {
    const denied = launcher({ permission: "denied" });
    assert.equal(await denied.manage("enable"), "denied");
    assert.deepEqual(denied.requests, []);
    const changed = launcher({ configAccount: "bob" });
    assert.equal(await changed.manage("enable"), "unavailable");
    assert.deepEqual(changed.requests.map(({ method }) => method), ["GET"]);
    assert.equal(changed.subscriptions(), 0);
});


test("a stalled provider exits opt-in without registering a partial subscription", async () => {
    const browser = launcher({ providerHangs: true });
    await assert.rejects(browser.manage("enable"), /Push provider timed out/);
    assert.deepEqual(browser.requests.map(({ method }) => method), ["GET"]);
});
