if (config.devServer) {
    config.devServer.host = "127.0.0.1";
    config.devServer.proxy = [
        {
            context: [
                "/api/auth/web-session", "/api/auth/register/start", "/api/auth/register/confirm",
                "/api/posts", "/api/playlists", "/api/story", "/api/comments", "/api/search", "/api/profiles", "/api/follows",
                "/api/blocks", "/api/about-us", "/api/votes", "/api/report-types",
                "/api/activity-notifications", "/api/messages", "/api/groups",
                "/api/crash-logs", "/api/contacts", "/api/notifications", "/media", "/socket.io",
            ],
            target: process.env.APP_BASE_URL || "http://127.0.0.1:5000",
        },
    ];
}
