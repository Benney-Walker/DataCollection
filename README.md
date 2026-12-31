# Member data collection: backend

Spring Boot API with a Postgres database. The admin's requests need a login; the ones the collectors' page uses do not.

`POST /api/login` starts a session, whose id is in an `HttpOnly` cookie that scripts on the page can't read. The pages send the admin's requests through their own address (`vercel.json` in their repository), because browsers such as Safari block cookies from another address. Sessions are kept in the database, so a restart logs nobody out. They end on logout or after 12 hours without use.

The login is `admin` / `admin` until `ADMIN_USERNAME` and `ADMIN_PASSWORD` are set. `SecurityConfig.java` lists what is open, and everything else needs the login.

Open to anyone with the address: listing the assemblies, saving a member, finding members by name, and opening or updating one member.

| Endpoint | What it does |
| --- | --- |
| `POST /api/login` | Logs the admin in: `username` and `password` as form fields. 401 if they are wrong |
| `GET /api/login` | 200 while logged in, 401 if not |
| `POST /api/logout` | Ends the session |
| `GET /api/assemblies` | Lists the assemblies |
| `POST /api/assemblies` | Adds one: `{"name": "..."}` |
| `PUT /api/assemblies/{id}` | Renames one: `{"name": "..."}`. Its members stay linked |
| `POST /api/submissions` | Saves one member: `{"id": "<uuid>", "assemblyId": 1, "data": {...}}` |
| `GET /api/assemblies/{id}/submissions` | Lists the members of one assembly |
| `GET /api/assemblies/{id}/members?search=ama` | Finds up to 20 members by name |
| `GET /api/submissions/{id}` | Opens one member: `{id, assemblyId, version, data}` |
| `PUT /api/submissions/{id}` | Replaces a member's answers: `{"version": 1, "data": {...}}`. 409 if someone else changed them first |
| `PUT /api/submissions/{id}/assembly` | Moves a member to another assembly: `{"from": 1, "to": 2}` |
| `POST /api/assemblies/{id}/import` | Adds up to 1000 members: `{"rows": [{"id": "<uuid>", "data": {...}}]}`. Saves all or none, and skips ids already saved |
| `GET /api/duplicates` | Lists groups with the same name and birth date in one assembly that the admin has not decided on yet. `?all=true` adds the ones already kept |
| `POST /api/duplicates/resolve` | Keeps some and removes the rest: `{"keep": [{"id", "version"}], "remove": [...]}` |

Typed-in answers such as names, hometown and occupation are saved in all caps. Dropdown choices, dates, phone and email are not changed.

Removed duplicates are copied to the `removed_members` table first, so a mistake can be undone.

The field names in `data` are in `MemberField.java`, and the tables are in `schema.sql`, which runs at startup.

Settings: `DB_URL` (a `jdbc:postgresql://` address), `DB_USER`, `DB_PASSWORD`, `ALLOWED_ORIGINS`, `ADMIN_USERNAME`, `ADMIN_PASSWORD` and `PORT`.
Running the app or its test needs a Postgres database.
