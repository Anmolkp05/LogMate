# LogMate

A work diary for many people. Each person updates their own diary by talking to their own Claude, and shows chosen entries on a public portfolio page.

**Status:** early development, not deployed yet. The code still has one owner and one API key.

## Plan for version 1

1. Project setup (done)
2. Prove that Claude can sign in through OAuth
3. Isolation: no user can read or change another user's entries
4. Accounts with Google login
5. Connect each user's Claude through OAuth
6. Pagination, request limits and private diary entries
7. Dashboard and portfolio per user
8. Go live

## Run it on your laptop

You need Java 21 and Docker.

```bash
docker compose up -d                                  # starts PostgreSQL
export LOGMATE_API_KEY=any-random-text-16-chars-min   # Windows PowerShell: $env:LOGMATE_API_KEY="..."
./mvnw spring-boot:run                                # Windows: mvnw.cmd spring-boot:run
```

Then open `http://localhost:8080/actuator/health`. It should say `UP`.
If port 5432 is already in use, stop the other PostgreSQL first.

## Run the tests

```bash
./mvnw verify
```

Docker must be running, because the tests start their own throwaway PostgreSQL.
