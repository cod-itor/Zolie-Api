# Zolie API

Backend for Zolie: social feed, Reels, stories, 18+ dating and messaging in one account.
Spring Boot 4, Java 21, JPA, PostgreSQL 16 with PostGIS, Flyway, STOMP WebSocket.

## Run it

1. Copy `.env.example` to `.env` and set `DB_USERNAME`, `DB_PASSWORD`, `STORAGE_ACCESS_KEY` and `STORAGE_SECRET_KEY`.
2. Start the database and the file storage: `docker compose up -d`
3. Start the API: `./gradlew bootRun` (or run `ZolieApiApplication` from the IDE)
4. Open Swagger: http://localhost:8080/swagger-ui.html

To run the API in Docker too: `docker compose --profile app up -d --build`

Flyway creates and updates the schema on startup (`src/main/resources/db/migration`).
Hibernate only validates that the entities match it.

## Test in Swagger

With `DEV_AUTH_ENABLED=true` in `.env` you do not need Firebase:

1. Click **Authorize** and enter `dev:dara` (any lowercase name, 3 to 30 characters).
2. Call `POST /api/v1/me/sync` once to create that account.
3. Use a second token such as `dev:sophea` (another browser or a private window) for follows, chats and dating.
4. Add `:admin` (`dev:boss:admin`) for the `/admin` endpoints.

Uploads go to RustFS (the `storage` service): call `POST /media/upload-url`, send the file to the returned
`uploadUrl` with `PUT` and the same `Content-Type`, then call `POST /media/{id}/complete`.
With `STORAGE_ENDPOINT` empty the API uses a fake storage and the `PUT` can be skipped.

The endpoint names, groups and order shown in Swagger come from one file,
`src/main/resources/api-guide.yaml`. Add every new endpoint there; a test fails if one is missing.

## Live events

Connect a STOMP client to `ws://localhost:8080/ws` with the header `Authorization: Bearer <token>`, then subscribe
to the queues you need. Only these `/user/queue/*` destinations can be subscribed; every event goes only to people
allowed to see the item (private accounts, audiences, close friends and blocks in both directions are respected).

| Queue | Events |
|---|---|
| `/user/queue/messages` | a new message (`MessageResponse`); `{"event":"message_updated","message":{...}}` after an edit or when a link preview arrives; `{"event":"message_removed","conversationId","messageId","forEveryone"}` after unsend (`true`) or delete for me (`false`, only to my own devices) |
| `/user/queue/acks` | `{"clientMessageId","messageId","createdAt"}` after sending over the socket |
| `/user/queue/receipts` | `{"conversationId","readerId","readUpTo","type":"read"}`; `{"type":"delivered","conversationId","userId","deliveredUpTo"}` (only when that person has read receipts on) |
| `/user/queue/reactions` | `{"conversationId","messageId","userId","emoji"}` (`emoji` is null when removed) |
| `/user/queue/conversations` | `{"conversationId","event"}` with `created`, `updated`, `members_changed`, `removed`, `pinned`, `unpinned` |
| `/user/queue/typing` | `{"conversationId","userId","typing"}` |
| `/user/queue/notifications` | `{"notification":{...},"unreadCount"}` |
| `/user/queue/feed` | `{"type":"new_post","postId","authorId","createdAt"}` and `{"type":"post_removed","postId"}` to followers (public and followers posts) or close friends (close_friends posts); private posts send nothing |
| `/user/queue/stories` | `{"type":"new_story","storyId","authorId"}` and `{"type":"story_removed","storyId","authorId"}` to followers (`everyone`) or close friends |
| `/user/queue/posts` | for watched items: `{"type":"stats","targetType":"post"\|"reel","id","likeCount","commentCount","topReactions"}` (at most one per item every 500 ms), `{"type":"new_comment","targetType","id","commentId","parentId"}`, `{"type":"poll","postId","totalVotes","options":[{"id","voteCount","percent"}]}` |
| `/user/queue/media` | `{"type":"reel_status","reelId","status":"ready"\|"failed"}` to the Reel's author |
| `/user/queue/presence` | `{"type":"presence","userId","online","lastActiveAt"}` when a chat partner's first socket connects or last socket closes; both people must have "show online status" on |
| `/user/queue/errors` | `{"status","code","message"}` when a socket command fails |

Send to the server:

| Destination | Body |
|---|---|
| `/app/conversations/{id}/messages` | same as `POST /conversations/{id}/messages` |
| `/app/conversations/{id}/typing` | `{"typing":true}` |
| `/app/conversations/{id}/read` | `{"lastReadMessageId"}` |
| `/app/conversations/{id}/delivered` | `{"lastMessageId"}`, send it when the socket receives messages so the sender sees "delivered" |
| `/app/watch` | `{"posts":[ids],"reels":[ids]}`, at most 50 in total; replaces this connection's previous list, `{}` clears it. Items you cannot see are ignored. Watches end when the connection closes or `/user/queue/posts` is unsubscribed. |

## Structure

```
controller/     REST and WebSocket endpoints
service/        service interfaces
service/impl/   business rules
repository/     Spring Data repositories and SQL
model/          JPA entities, enums and composite keys
dto/            request and response records
mapper/         entity to response mapping
security/       token check, current user, rate limiter
config/         security, Swagger, WebSocket, storage, Firebase
exception/      error codes and the error response format
job/            scheduled jobs
```

## Settings (`.env`)

| Variable | Needed for | Notes |
|---|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | Always | Must point at PostgreSQL with PostGIS (the `db` service in `compose.yaml`) |
| `DEV_AUTH_ENABLED` | Local testing | `true` allows `dev:<name>` tokens. The app refuses to start if this is `true` while Firebase is configured |
| `FIREBASE_CREDENTIALS_PATH` | Real login, push, account deletion | Path to the Firebase service account JSON, kept outside the repo |
| `STORAGE_ENDPOINT`, `STORAGE_BUCKET`, `STORAGE_ACCESS_KEY`, `STORAGE_SECRET_KEY` | Real uploads and Reel processing | RustFS (the `storage` service) or any S3-compatible storage. The bucket is created on start. Empty endpoint means fake storage |
| `STORAGE_PUBLIC_ENDPOINT` | Uploads from a phone | Address of the storage as the phone sees it. `http://10.0.2.2:9100` for the Android emulator |
| `STORAGE_PUBLIC_BASE_URL` | Optional | Public address in front of the bucket, for permanent file links |
| `STORAGE_REGION` | Optional | Defaults to `us-east-1` |
| `FIREBASE_WEB_API_KEY` | Password login (`POST /auth/password-login`) | The `api_key` from the app's google-services.json |
| `RESEND_API_KEY`, `EMAIL_FROM` | Email codes (login, password reset, verification) | Resend API key and a sender on a domain verified in Resend. Empty means codes are not emailed |
| `WEB_APP_URL` | "That wasn't me" link in new-login emails | Website address. The link opens `<WEB_APP_URL>/not-me?token=...`, which calls `POST /auth/not-me`. Empty means the email tells people to use the app instead |
| `CORS_ALLOWED_ORIGINS` | Admin dashboard in a browser | Comma-separated origins |
| `FORWARD_HEADERS` | Running behind Caddy, Nginx or Cloudflare | Set to `native` so rate limits see the real client address |
| `SWAGGER_ENABLED` | Public servers | Set to `false` to hide Swagger UI |

Reel processing needs `ffmpeg` and `ffprobe` on the machine; the Docker image already includes them.

## Tests

`./gradlew test` runs the safety-rule tests against the database in `.env`, so start it first with `docker compose up -d`.

## Deploy on a server

`deploy/` runs everything on one Linux server with Docker: database, file storage, API, and Caddy for HTTPS.

1. Open ports 80 and 443 on the server and point two names at it, one for the API and one for file uploads.
2. Copy the project to the server, then `cd deploy`, `cp .env.example .env` and fill it in.
3. `docker compose up -d --build`

Caddy gets the certificates by itself. Only ports 80 and 443 are published.

## Before going public

Set `DEV_AUTH_ENABLED=false`, set `FIREBASE_CREDENTIALS_PATH` and the `STORAGE_*` values, put the API behind HTTPS,
and set `FORWARD_HEADERS=native`. Never commit `.env`.
