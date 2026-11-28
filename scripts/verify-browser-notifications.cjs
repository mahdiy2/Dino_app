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
