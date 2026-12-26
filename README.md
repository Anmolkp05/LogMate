# LogMate

A private diary for everyone. Each person updates their own tasks, achievements and learnings by talking to their own Claude, and only they can see them.

**Status:** early development, not deployed yet. People can log in with Google and use the REST API. Claude cannot connect yet: `/mcp` stays closed until step 5.

## Plan for version 1

1. Project setup (done)
2. Prove that Claude can sign in through OAuth (done)
3. Isolation: no user can read or change another user's entries (done)
4. Accounts with Google login (done)
5. Connect each user's Claude through OAuth
6. Pagination, request limits and the diary entry type
7. Personal dashboard
8. Go live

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

## Run the tests

```bash
./mvnw verify
```

Docker must be running, because the tests start their own throwaway PostgreSQL.
