// Platform background work shared by the launcher and the service worker.
(() => {
    const syncTag = "secmessage-crash-logs";
    const queueLimit = 50;
    const batchSize = 10;

    function openQueue() {
        return new Promise((resolve, reject) => {
            const request = indexedDB.open("secmessage-crash-logs", 1);
            request.onupgradeneeded = () => {
                request.result.createObjectStore("reports", { autoIncrement: true });
            };
            request.onsuccess = () => resolve(request.result);
            request.onerror = () => reject(request.error);
        });
    }

    async function transaction(mode, run) {
        const db = await openQueue();
        try {
            return await new Promise((resolve, reject) => {
                const tx = db.transaction("reports", mode);
                const result = run(tx.objectStore("reports"));
                tx.oncomplete = () => resolve(result);
                tx.onabort = () => reject(tx.error);
            });
        } finally {
            db.close();
        }
    }

    function enqueue(report) {
        return transaction("readwrite", store => {
            store.add(report);
            const count = store.count();
            count.onsuccess = () => {
                let excess = count.result - queueLimit;
                if (excess <= 0) return;
                const cursor = store.openCursor();
                cursor.onsuccess = () => {
                    if (!cursor.result || excess <= 0) return;
                    cursor.result.delete();
                    excess -= 1;
                    cursor.result.continue();
                };
            };
        });
    }

    async function drain() {
        const entries = await transaction("readonly", store => {
            const reports = store.getAll(null, batchSize);
            const keys = store.getAllKeys(null, batchSize);
            return { reports, keys };
        });
        for (const [index, report] of entries.reports.result.entries()) {
            const response = await fetch("/api/crash-logs", {
                method: "POST",
                credentials: "omit",
                headers: { "Content-Type": "application/json" },
                body: JSON.stringify(report),
                signal: AbortSignal.timeout(10_000),
            });
            if (!response.ok && response.status !== 400) {
                throw new Error("Crash upload pending");
            }
            await transaction("readwrite", store => store.delete(entries.keys.result[index]));
        }
        return entries.keys.result.length === batchSize;
    }

    const flush = () => navigator.locks.request(syncTag, drain);

    function notificationRoute(payload) {
        if (!payload || typeof payload.account !== "string" ||
            !payload.account.trim() || payload.account.length > 80) return null;

        switch (payload.kind) {
            case "activity":
                return "#activity";
            case "private":
                if (typeof payload.sender === "string" && /^[A-Za-z0-9._-]{1,80}$/.test(payload.sender)) {
                    return "#chat/" + encodeURIComponent(payload.sender);
                }
                return null;
            case "group":
                if (Number.isInteger(payload.groupId) && payload.groupId > 0 && payload.groupId <= 2147483647) {
                    return "#group/" + payload.groupId;
                }
                return null;
            default:
                return null;
        }
    }

    async function activeNotificationAccount(account) {
        try {
            const response = await fetch("/api/auth/web-session", {
                credentials: "same-origin",
                cache: "no-store",
                signal: AbortSignal.timeout(5_000),
            });
            return response.ok && (await response.json()).username === account;
        } catch {
            return false;
        }
    }

    async function showPushNotification(event) {
        let payload;
        try {
            payload = event.data?.json();
        } catch {
            return;
        }
        if (!notificationRoute(payload) || !await activeNotificationAccount(payload.account)) return;

        const { account, kind } = payload;
        const data = { account, kind };
        if (kind === "private") data.sender = payload.sender;
        if (kind === "group") data.groupId = payload.groupId;
        const options = {
            body: kind === "activity" ? "You have new activity." : "You have a new message.",
            data,
        };
        if (typeof payload.eventId === "string" && /^[A-Za-z0-9._:-]{1,128}$/.test(payload.eventId)) {
            options.tag = "secmessage:" + kind + ":" + payload.eventId;
        }
        await self.registration.showNotification("SecMessage", options);
    }

    async function openPushDestination(payload) {
        const route = notificationRoute(payload);
        const destination = new URL(self.registration.scope);
        if (route && await activeNotificationAccount(payload.account)) destination.hash = route;
        const windows = await self.clients.matchAll({ type: "window" });
        const existing = windows.find(client => client.url === destination.href);
        if (existing) await existing.focus();
        else await self.clients.openWindow(destination.href);
    }

    if (typeof document === "undefined") {
        self.addEventListener("push", event => {
            event.waitUntil(showPushNotification(event));
        });
        self.addEventListener("notificationclick", event => {
            event.notification.close();
            event.waitUntil(openPushDestination(event.notification.data));
        });
        self.addEventListener("sync", event => {
            if (event.tag === syncTag) {
                event.waitUntil(flush().then(more => {
                    if (more) return self.registration.sync.register(syncTag);
                }));
            }
        });
        return;
    }

    if (!("serviceWorker" in navigator) || !navigator.locks) return;
    const registration = navigator.serviceWorker.register("platform-background.js").catch(() => null);

    async function schedule() {
        const worker = await registration;
        if (worker?.sync) await worker.sync.register(syncTag).catch(() => {});
        try {
            while (await flush()) {
                // Drain existing batches on startup or reconnect while the page is available.
            }
        } catch {
            // The persisted queue can be retried by Background Sync or the next launch.
        }
    }

    function record(kind) {
        void enqueue({
            event_id: crypto.randomUUID(),
            app_version: "wasm",
            app_version_code: 0,
            thread_name: "browser",
            exception_type: kind,
            stack_trace: kind,
            occurred_at: new Date().toISOString(),
            device_model: "browser",
            device_manufacturer: "unknown",
            os_version: "unknown",
            sdk_int: 0,
            build_type: "wasm",
        }).then(schedule).catch(() => {});
    }

    addEventListener("error", event => {
        if (event.filename && new URL(event.filename, location.href).origin === location.origin &&
            new URL(event.filename, location.href).pathname.endsWith("/composeApp.js")) {
            record("BrowserAppError");
        }
    });
    addEventListener("unhandledrejection", event => {
        if (event.reason instanceof WebAssembly.RuntimeError) record("BrowserWasmRuntimeError");
    });
    addEventListener("online", () => void schedule());
    void schedule();
})();
