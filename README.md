# LogMate

A private diary for everyone. Each person updates their own tasks, achievements, projects, learnings and diary notes by talking to their own Claude, or by hand, and only they can see them.

**Status:** version 1 is live at [logmate-09kk.onrender.com](https://logmate-09kk.onrender.com). People can log in with Google and connect their own Claude, which then works only on their entries. The dashboard shows everything they saved.

## Plan for version 1

1. Project setup (done)
2. Prove that Claude can sign in through OAuth (done)
3. Isolation: no user can read or change another user's entries (done)
4. Accounts with Google login (done)
5. Connect each user's Claude through OAuth (done)
6. Pagination, request limits and the diary entry type (done)
7. Personal dashboard (done)
8. Go live (done)

## Run it on your laptop

You need Java 21, Docker and a Google OAuth client (free, see below).

```bash
cp .env.example .env       # then paste your two Google values into .env
docker compose up -d       # starts PostgreSQL
./mvnw spring-boot:run     # Windows: mvnw.cmd spring-boot:run
```

Then open `http://localhost:8080` and sign in with Google.
If port 5432 is already in use, stop the other PostgreSQL first.

To try the REST API, use `requests.http` or the Postman collection. Both explain how to borrow the login from your browser.

### Get the Google OAuth client

1. Open the [Google Auth Platform](https://console.cloud.google.com/auth/overview) and create a project named LogMate.
2. Press **Get started**. App name: LogMate. Audience: **External**. Add your email where it asks for one.
3. Open **Clients**, press **Create client** and choose **Web application**.
4. Under **Authorized redirect URIs** add exactly `http://localhost:8080/login/oauth2/code/google`
5. Press **Create** and copy the client ID and the client secret into `.env`. Google shows the full secret only once.

`.env` is ignored by Git. Never commit the secret or paste it into a chat.

## Connect Claude

**Claude on the web, desktop and mobile:** open Customize > Connectors > Add custom connector, and enter `https://logmate-09kk.onrender.com/mcp`. Then press Connect, sign in with Google and press Allow. Claude's Free plan allows one custom connector.

**Claude Code with LogMate on your laptop:** start LogMate first. Claude Code runs on your laptop too, so it can reach `localhost`:

```bash
claude mcp add --transport http logmate http://localhost:8080/mcp
claude mcp login logmate      # opens the browser: sign in with Google, then press Allow
claude                        # then say: "add a task to LogMate: revise binary search"
```

Use `localhost`, not `127.0.0.1`: the address must be exactly the one that LogMate puts in its tokens.

Claude on the web can't use the `localhost` address, because it connects from Anthropic's servers.

How it works: Claude gets an access token for 15 minutes and a refresh token for 30 days. The access token holds your LogMate user id, and every tool reads the user from there. **Disconnect Claude** on your page deletes the refresh token.

In production two more settings matter. Render fills in both by itself (see `render.yaml`):

| Setting | What it is |
| --- | --- |
| `OAUTH_SIGNING_KEY` | Secret that signs the access tokens, at least 32 random characters. On a laptop it can stay empty |
| `APP_URL` | The public address of LogMate. Only needed for your own domain |

## The dashboard

After the login you land on `/dashboard`, and only you can see it. You can do everything here by hand, so LogMate also works without Claude.

- **Add** has one required field, the title. Details, tags, a link and another date are optional.
- **Edit** changes an entry or deletes it for good.
- **Overview** shows if your Claude is connected, your open tasks, your streak (days in a row with an entry), a timeline of the newest eight entries and finished tasks, and a calendar of the last 26 weeks. A stronger colour means more entries on that day.
- **One tab per type** shows the full list, 20 entries at a time. Tasks can be filtered by status.
- **Mark done** (the circle next to a task) finishes it with one click. **Undo** brings it back, and so does a click on the tick of a finished task.
- The colours follow the light or dark mode of your computer.

## Limits

LogMate runs on a small free server, so everybody gets a fair share:

| What | Limit | What happens after it |
| --- | --- | --- |
| Requests from one person's Claude | 60 a minute | Status 429 until the next minute |
| Sign-in and token requests from one IP address | 20 a minute | Status 429 until the next minute |
| Entries per person | 5,000 | An error that asks to delete some old ones |
| The free-form `extra` field of one entry | 10,000 characters | An error, and nothing is saved |
| Entries in one answer | 20, or up to 50 with `size` | `hasMore` is true, so ask for the next `page` |

The first two are settings in `application.properties`.

## Put it online

Everything runs on free plans, and the app and the database both sit in Singapore, close to India and to each other.

1. **Neon** (database): create a project named `logmate` with Postgres 17 in AWS Singapore. Copy the direct connection details, with connection pooling switched off.
2. **Google**: create a second OAuth client named `LogMate live`, so the laptop and the live app never share a secret.
3. **Render** (runs the app): in its own workspace choose **New > Blueprint** and pick this repository. Render reads `render.yaml` and asks for the five values below.
4. **Google again**: add `https://YOUR-ADDRESS.onrender.com/login/oauth2/code/google` to the live client's redirect URIs.
5. **Pinger**: call `/actuator/health/liveness` every 10 minutes. A sleeping free server needs minutes to start, and Claude waits only 10 seconds. This check doesn't touch the database, so Neon can still sleep.

| Setting | Example |
| --- | --- |
| `DB_URL` | `jdbc:postgresql://ep-xxx.ap-southeast-1.aws.neon.tech/neondb?sslmode=require` (starts with `jdbc:`, no username or password inside) |
| `DB_USERNAME`, `DB_PASSWORD` | From Neon |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | From the `LogMate live` client |

Render makes `OAUTH_SIGNING_KEY` itself and sets `TZ` to Indian time, so "today" is the Indian date for everybody.

After that, every merge to `main` goes live by itself once the tests pass.

## Run the tests

```bash
./mvnw verify
```

Docker must be running, because the tests start their own throwaway PostgreSQL.
