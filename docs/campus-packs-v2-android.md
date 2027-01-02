# Android Campus Packs v2

Android now has a bounded, declarative importer for the Campus Packs v2 format used by
NexioSchedule/edu-ai-dock. It downloads the v2 catalogue and a selected package directly
from the configured pack host, maps timetable rows to BreezeTimetable `Course` values, and
then uses the existing preview/confirm/save import path.

The Android source selector uses this default catalogue URL:
`https://raw.githubusercontent.com/HaoZai000/edu-ai-dock/main/campus-packs/index.json`.
Each accepted catalogue entry must use the exact relative package path `packs/<id>.json`;
the downloaded package `id` and `version` must match the catalogue entry before it is cached.

## Scope

- The Android subset supports exactly one capability with `id=timetable` and
  `kind=timetable` per package. Other declared capabilities (records, grades, exams,
  classroom search, and future kinds) are retained only as catalogue metadata and are
  ignored by the Android importer.
- Both package shapes are supported: `once` packages with row week ranges, and flat weekly
  rows with a day expression. `mergeAdjacent` can combine adjacent sections with the same
  course, teacher, room, note and week set.
- Supported request methods are `GET`, `POST`, `PUT`, and `DELETE`; form pairs, simple JSON
  objects, headers, UTF-8 text/JSON responses, in-memory cookies, prepare steps, and basic
  login steps are supported.
- The expression evaluator is a small allow-listed language. It has literals, arrays,
  identifiers, indexing, arithmetic/boolean operators, `?:`, and bounded built-ins such as
  `str`, `int`, `pick`, `weekRanges`, `sections`, `regexFirst`, `regexReplace`, `urlEncode`,
  and `md5`. It never evaluates JavaScript, reflection, function declarations, loops, or
  arbitrary property access. Regex input is capped at 64 KiB and patterns at 128 characters;
  common nested-quantifier shapes are rejected to limit Java regex backtracking.
- The selector is now the **选择学校** entry (`EduImportPickerScreen`): its 学校导入 tab lists
  local adapted schools and school packages from the validated catalogue, and its 通用工具
  tab lists the non-school timetable packages. Opening a package renders its validated
  fields, runs the package directly on the device, and shows the same merge/overwrite course
  confirmation choices used by the existing import flow. See the root project's
  `docs/教务导入跨端学校选择页改造-20261220.md` for the final UI and runtime verification.

Grades, exams, classroom/room search, records, captcha models, arbitrary JSON body
expressions, binary responses, custom character sets, manual redirect semantics,
`acceptHttpError`, fallback candidates, and other richer Nexio capabilities are intentionally
unsupported and are never executed. A package with one valid timetable capability may still
declare those unsupported capabilities; they are ignored. The legacy 143-entry dynamic
JavaScript school index is not imported or
evaluated; it is separate from the 17 v2 packages (8 school and 9 tool packages).

## Network and storage rules

- Remote catalogue and package URLs must use HTTPS, have no user-info or fragment, and resolve
  to a public address. Loopback, link-local, private, multicast, carrier-grade NAT, local
  hostnames, and unsafe DNS results are rejected to reduce SSRF risk.
- Redirects are disabled in OkHttp and followed manually for at most three hops. Every hop must
  remain HTTPS and on the original host. Catalogue responses are capped at 1 MiB and package/
  timetable responses at 4 MiB; connect/read/write/call timeouts are bounded.
- The repository constructor performs only structural URL validation. DNS resolution and private
  address checks run on the IO request path, so opening the Compose source selector never blocks
  the main thread on `InetAddress.getAllByName`.
- Package JSON and the catalogue are atomically cached under the app's private no-backup
  directory. Account fields, passwords, API keys, cookies and response bodies are not persisted.
  They remain in memory for the current import only. The importer does not send school
  credentials or academic data through the BreezeTimetable API.
- Plain HTTP is rejected, including upstream packs that still advertise an `http://`教务地址.
  Such a pack must be corrected to HTTPS before it can be used in this Android subset.

## Verification

`app/src/test/java/com/yunshu/time/edu/campus/CampusPackParserTest.kt` covers legal and
future catalogue protocols, invalid ids/paths/categories, unsupported capabilities and request
features, HTTPS/SSRF checks, and fixture rows mapped to normalized courses. Run from the
Android project with Gradle and temporary directories on E: (to avoid filling C:):

```powershell
$env:GRADLE_USER_HOME='E:\dsh\gradle-home'
$env:TEMP='E:\dsh\tmp-breeze-android-engine'
$env:TMP='E:\dsh\tmp-breeze-android-engine'
.\gradlew.bat :app:testDiagnosticUnitTest --tests com.yunshu.time.edu.campus.CampusPackParserTest
```

- At the Campus Packs engine stage, an intermediate `app-debug.apk` was installed as a smoke
  test (16,136,785 bytes, SHA-256 `9FC4BF29984932E82EDC968BB8F5469B32EC92C65FF42A5F25B6D11A11775861`).
  That is a historical build, not the final picker deliverable. After the selector redesign,
  the final Debug APK and actual emulator evidence are recorded in the root verification
  document. Real remote package execution still timed out on the test network and is not claimed.
