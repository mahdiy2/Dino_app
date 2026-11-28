// Keep the crash queue available to both the launcher and the service worker.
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

    if (typeof document === "undefined") {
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
