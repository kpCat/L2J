# PHANTOM-COMBAT-V2-RUNTIME-READINESS-043

**IMPLEMENTED / TESTED / READY_FOR_DEPLOYMENT / NOT_DEPLOYED**

## D1 / K0. Baseline и рабочий Bartz

Локальный HEAD и свежий GitHub ref `feature/phantom-world` совпали с `54e8dfeb5156482cff35074ab325c179c56a1cbf`. Предок 042 `41699af78d6c60985c56bdc8e490bb1c463c5af1` подтверждён. Между ним и baseline 25 путей. Все восемь SHA-256 и размеров из манифеста пакета 043 сошлись.

На момент аудита GS 10964 от 3 декабря 23:37:07 EET слушал 127.0.0.1:7777. LoginServer 20212 от 13:26:35 слушал 2106 и 9014, MariaDB Bartz 20424 от 13:26:18 слушала 33331. PID и время запуска GS совпали с записью владельца. `START.cmd` через `OwnerRuntime.ps1` и `STARTGS.cmd` через `BartzGameServer.ps1` читают одну `dist/game/java.cfg` и выставляют `dist/game` как cwd GameServer. Фактические аргументы содержали `-Xmx12g -Xms2g`. Все три флага V2 отсутствовали. Канонический каталог V2 ещё отсутствовал. Геофайлов 203. Observer завершился по сроку 4 декабря в 07:00:01 EET, сохранил 438 замеров и 44 валидных цикла.

### Совместимость на диске

| Вход | Размер | SHA-256 / доказательство |
| --- | ---: | --- |
| Установленный GameServer 036, commit `11f64c8f57bab8d2b874aeaf573f478c879607db` | 13 331 081 | `6106B26298E31CDEADC14B147CDD348C9BF670250F48067C4B8758690F72B386`. `javap` локальной копии показал только `setReferenceSkill(int)`. |
| Точный Git blob скрипта 036 `0848bb6ff3b947df0db1f2fb2c23906659ee1f64` | 3 607 | `492EB66A847313EC1C84E8110D66E868D7B4E7E8C14D4DB60484A76A5E34631F`. Скопированный JAR 036 и этот скрипт компилируются вместе, exit 0. |
| Рабочий `Summon.java`, checkout 042, нормализованный Git blob `411178bb9e7e254b8de96e36a41f4ad916f3321f` | 3 701 | `37AD8C40CB1F3A53BC7160C8657D3F1D557B55896F59AD7E90A8013FE98BEABC`. С JAR 036 компиляция exit 1 на строке 80, ожидается `int`, передан `Skill`. |

**Перезапуск JAR 036 с текущим скриптом 042 несовместим.** Работающая JVM продолжает работу. Проверка относится к следующему старту или перекомпиляции. Единственный изменившийся tracked путь в `dist/game/data/scripts` от commit 036 до baseline — `handlers/skill/effects/Summon.java`.

## D2 / K1–K2. Opt-in и происхождение V1

Штатный `PhantomCombatExperience.start` сперва загружает V1. Shadow получает именно выбранные байты с уже проверенным CRC32C из текущего checkpoint или принятого fallback. Существующее хранилище публикует V1-архив и его pin под эксклюзивным writer lock. Маркер `native-runtime-v2.lineage` закрепляет UUID, fingerprint через контрольную сумму и SHA-256 архива либо пустой bootstrap. Валидация старых сегментов и packed runs проверяет источник. Архив V1 сам по себе даёт ноль NATIVE-квитанций. Смена текущей ревизии V1 не меняет архив.

OFF действует по умолчанию. Для будущего Bartz используются флаги `phantom.combat.knowledgeV2.shadow=true`, `phantom.combat.knowledgeV2.linkedAttacks=true` и явный абсолютный `phantom.combat.knowledgeV2.directory`. Допустимый путь внутри обычного dist — `dist/learned/combat-v2`. DB-free запуск сохраняет внешний абсолютный путь с существующим родителем. Проверяются реальные пути, links/reparse, принадлежность каталога, fingerprint и single writer. При отказе запуска состояние `REFUSED` доступно в журнале текущего boot, а V1 продолжает обычную работу.

## D3 / K4. Приём, checkpoint и остановка

Горячий путь использует `tryLock` и ограничивает очередь 4 096 наблюдениями. Вторая пачка не больше 4 096 записей может быть на checkpoint. Дисковые операции идут в существующем scheduler и при финальном drain. Admission, подтверждённая запись и дубликаты имеют отдельные счётчики. Сбои без подтверждённого размещения сохраняют pending до повтора либо приводят к fail-closed. При потере ответа после подтверждённого commit зачёт опирается на точное изменение durable ledger. Ни очередь, ни pending до confirmed commit не являются crash-durable.

Остановка блокирует дальнейший приём, отменяет расписание, дожидается in-flight checkpoint, сохраняет V1 и досохраняет V2. Ошибка V1, незакрытая запись либо ошибка close идёт в `finalKnowledgeSaveFailed`. `CLOSED` в файле показывает закрытую admission и выгруженные пачки. Операторское подтверждение сохранения требует также `knowledgeSaved=true` в квитанции `STOPGS`. При ошибке освобождения writer lock текущий boot получает отдельное сообщение `DEGRADED` в журнале.

Файл `runtime-status.json` версии 1 заменяется атомарно. Boot, PID, время запуска и UTC-метка отделяют счётчики разных сессий и позволяют определить устаревший файл. `accepted` и `admittedByKind` показывают приём, `committed` и `committedByKind` показывают подтверждённую запись за boot. `duplicate` и разбиение отказов учитываются отдельно. `nativeReceipts` показывает размер сохранённой линии с предыдущими boot. `legacyRevision` относится к первому архиву, `v1Revision` к последней известной сохранённой ревизии V1. В непакованной линии ordinal называется `logicalCommits`, а `revision` обозначает ревизию packed manifest. Ни один счётчик не обозначает победы или награды.

## D4 / K2–K4. DB-free доказательство

Точный вход из Git V1 имел 274 464 байта и SHA-256 `c556ac9604e7866386d0536822d3fef8890000a5ff0e2daf11ed9b02e973c3f7`. Ревизия 2196, CRC32C 3855096729, 298 shared, 1 542 personal и 2 196 sample keys. Первый `ACTIVE` подтвердил тот же архив и ноль NATIVE. В JVM 33724 реальный cast 1177:5 через штатный 038 witness изменил HP на 20,000 и поднял V1 до 2197. Обычные melee и bow удары дали две самостоятельные basic-квитанции. В V2 первая JVM сохранила три записи из пяти admissions, две классифицировала как replay. Cast по маршруту 038 отмечен как `other`, отдельный счётчик `soloSkill` равен нулю. Точный архив и V1 previous остались на 2196.

Контроль `PhantomCombatRuntime043Checks` проверил OFF, double start/stop, поздний checkpoint, отказ при writer lock, неверном пути, постороннем содержимом, fingerprint mismatch, SIM и искажении архива. Валидный previous принимается после испорченного current, оба испорченных файла дают отказ, отсутствие обоих даёт закреплённый `EMPTY_BOOTSTRAP`. Линия с пустым bootstrap не получает V1 при позднем появлении файла.

Отдельная проверка fault hooks зафиксировала повтор после сбоя до публикации, потерю ответа после durable commit, заполнение 4 096 мест при отдельном pending, ожидание in-flight checkpoint и две точные записи после drain. При неподтверждённом commit закрытие завершилось ошибкой, а подтверждение нашлось при холодном восстановлении. Инъекция отказа финальной записи статуса прошла по production callback `finalKnowledgeSaveFailed`. Сетевой операторский транспорт `STOPGS` в DB-free JVM не запускался.

Контрольный RED собрался на исходном baseline и завершился exit 1 на ожидаемом отсутствии `runtime-status.json`. Первый compile изменений выявил двойное объявление `LegacySelection`. Первый native-прогон показал ошибочное ожидание счётчика `soloSkill` в тесте. Следующий выявил 10-секундный stock buff отражения при 14-секундном окне попыток. Фикстура теперь обновляет тот же stock buff перед попыткой, игровой witness сохранён с baseline.

Вторая JVM 34052 открыла те же три квитанции с новым `serverBoot` и прежней линией `a8619d22-f9fe-47f5-a95f-f8e10b35fd81`. Дальше штатные managed issuance и HP writer дали следующие квитанции. Проверено точное восстановление owner, actor, epoch, instance, spawn, skill/rank и происхождения связанного существа.

| Роль и действие | Номер native event | Object ID цели | Потеря HP |
| --- | ---: | ---: | ---: |
| SERVITOR, Mew, basic | 1 | 268435456 | 140 |
| OWNER, Warlock, basic | 2 | 268435456 | 11 |
| SERVITOR, Mew, skill 4261:4 | 8 | 268435456 | 333 |
| SERVITOR, Boxer, basic | 9 | 268436764 | 169 |
| PET, Wolf, basic | 10 | 268436768 | 15 |

| Boot / статус | Accepted | Committed | Duplicate | Exact NATIVE на диске | Queue / pending |
| --- | ---: | ---: | ---: | ---: | --- |
| 33724 / ACTIVE до действий | 0 | 0 | 0 | 0 | 0 / 0 |
| 33724 / ACTIVE после checkpoint | 3 | 2 | 1 | 2 | 0 / 0 |
| 33724 / CLOSED | 5 | 3 | 2 | 3 | 0 / 0 |
| 34052 / ACTIVE до действий | 0 | 0 | 0 | 3 | 0 / 0 |
| 34052 / ACTIVE после checkpoint | 6 | 5 | 1 | 8 | 0 / 0 |
| 34052 / CLOSED | 6 | 5 | 1 | 8 | 0 / 0 |

V1 остался на 2197 во второй JVM, а архив остался на 2196. Catalog fingerprint `31025f81eba7454bb015a7c5f0b4d7a7df6136e8d3e35ed71d846969af67cd1a`. JVM запускались с реальными `-D` флагами и candidate JAR в classpath. Штатный загрузчик скомпилировал effect и handler scripts. Призыв сохранил точный ранг активации из `Summon.java`. Обычные JDBC-пулы и тестовые серверы не поднимались.

## D5 / K5. Сборка, холодный снимок и кандидат

| Проверка в изолированном shadow | Результат |
| --- | --- |
| `ant -f L2J_Mobius_CT_2.6_HighFive/build.xml jar compile-tests` | Exit 0 за 87 с. Temurin 25.0.4.1, Ant 1.10.17, 2 481 production и 589 test, профиль 38/38, XML XSD PASS. Пять существующих предупреждений. |
| `ant -f L2J_Mobius_CT_2.6_HighFive/build.xml compile-tests` после исправления фикстуры | Exit 0 за 45 с. SHA-256 candidate JAR сохранён. |
| `PhantomCombatRuntime043Checks <owned-run>` | Exit 0. Bootstrap, негативные сценарии, bounded очередь и подтверждение при отказах. |
| `PhantomPickup109Checks native043-solo <owned-run>` | Exit 0. Три настоящие записи, два повтора, V1 2196 → 2197. |
| `PhantomPickup109Checks native043-linked <owned-run>` | Exit 0. Холодное открытие, пять новых записей, один повтор, exact ranks stock скрипта. |
| `PhantomCombatRuntime043Checks <owned-run> <closed-copy> <legacy-sha256>` | Exit 0. В отдельной JVM физическая копия сохранила lineage, 8 NATIVE и archived V1 до и после компактации. |
| `PhantomCombatKnowledge037Checks <root> <git-v1>`, `PhantomCombatKnowledge039Checks faults <root>` | Оба exit 0. Старый контракт V2/V1 и адресные сбои публикации. |
| `PhantomCombatWeapon041Checks`, `PhantomCombatLinked042Checks` | Оба exit 0. Stock оружие, активация и связанный контекст. |
| `javap -classpath <candidate-jar> org.l2jmobius.gameserver.model.actor.instance.Servitor` | Exit 0, присутствуют `setReferenceSkill(int)` и `setReferenceSkill(Skill)`. |

Холодный снимок содержал семь файлов на 280 244 байта. Совпадение размеров и SHA-256 проверено перед открытием копии. В него включены 68 настоящих байтов `writer.lock` с durable watermark и V1 pin, marker lineage, fingerprint, три подтверждённых сегмента и `legacy-v1.archive`. Манифест кандидата содержит все семь пар размер/SHA-256. Исходные хеши закрытого поколения проверены повторно перед уборкой. Тестовые данные V2 в Git не включались.

Кандидат расположен в `D:\Temp\Codex\PhantomWorld\PHANTOM-COMBAT-V2-RUNTIME-READINESS-043\candidate`. Манифест фиксирует baseline module tree `bca1254cfb5d014c846a3037c304e02ecced5463`, размеры и SHA-256 девяти протестированных входов и payload. `SHA256SUMS.txt` проверен повторным чтением.

| Payload | Байты | SHA-256 |
| --- | ---: | --- |
| `libs/GameServer.jar` | 13 679 413 | `9CBA7B835241CA3732D35CF5C9D4330009D8D3EE80788528A81146E20DDA8772` |
| `game/data/scripts/handlers/skill/effects/Summon.java` | 3 701 | `37AD8C40CB1F3A53BC7160C8657D3F1D557B55896F59AD7E90A8013FE98BEABC` |
| `rollback/036/Summon.java` | 3 607 | `492EB66A847313EC1C84E8110D66E868D7B4E7E8C14D4DB60484A76A5E34631F` |

Инструкция `ACTIVATE-ROLLBACK.md` описывает будущие STOPGS/STARTGS, exact flags и сохранение heap `12g/2g`, свежие V1 и навигационные знания, адресную резервную копию JAR/скрипта/конфигурации/BUILD_INFO, парную установку и парный откат. Lineage V2 при откате сохраняется, флаги отключаются. План снимка для Git привязан к закрытому writer и проверке скопированного поколения.

## D6 / K6–K7. Публикация, scope и уборка

| Gate | Результат |
| --- | --- |
| K0 | PASS. Fresh GitHub baseline, PID/порты, точные байты 036/042 и воспроизводимый mismatch. |
| K1 | PASS. OFF, выделенный путь, единственный writer, отказ для чужого каталога и источника. |
| K2 | PASS. Точные архив, fallback, empty/corrupt граница и сохранение pin после роста V1. |
| K3 | PASS. Два boot, 8 NATIVE, точные HP и происхождение, 3 replay за два boot. |
| K4 | PASS. Bounded admission, drain, сбои и холодное восстановление, вызов shutdown failure. |
| K5 | PASS. JDK25/Ant, stock script linkage, манифест кандидата и холодное чтение копии. |
| K6 | PASS. Эксплуатационная инструкция, отчёт и разграничение результатов isolated и Bartz. |
| K7 | Уборка и границы scope подтверждены. Независимый GitHub readback фиксируется вместе с SHA опубликованного коммита. |

В scratch `D:\Temp\Codex\PhantomWorld\PHANTOM-COMBAT-V2-RUNTIME-READINESS-043\g043` создан один Git shadow. После проверки маркера, канонического пути, reparse points, отсутствия принадлежащих задаче процессов и освобождения 48 writer locks удалено 88 237 файлов общим объёмом 1 415 757 038 байт. Сохранены семь файлов кандидата общим объёмом 13 701 259 байт. Это два устанавливаемых файла, скрипт 036 для отката, инструкция, манифест, суммы и маркер владения. Активных тестовых процессов, резервных копий живых данных и блокеров уборки нет.

Повторный аудит Bartz подтвердил прежние PID, времена запуска и слушатели. SHA-256 JAR 036 и стоящего на диске скрипта 042 совпали с исходным измерением. Поставка и перезапуск имеют статус `NOT_DEPLOYED`. MAIN3308, Computer Use и задача 044 имеют статус `NOT_RUN`.

### Scope

Изменения сосредоточены в пяти Java-файлах runtime и Store, четырёх файлах DB-free проверок и этом отчёте. Проверка lineage и NATIVE-источника переиспользует чтение сегментов, packed manifest и verified run из 039. Позитивные действия переиспользуют fixture 038/041 и stock activation 042. Java-слой `LocalRuntimeShutdown`, операторские launch scripts, stock combat, rates, caps и legacy TRAIN сохранены. Скрипт `Summon.java` включается в кандидат из checkout 042.

В `java/org/l2jmobius/gameserver/phantoms/combat` scope составляют `PhantomCombatExperience.java`, `PhantomCombatKnowledgeShadow.java`, `PhantomCombatKnowledgeStore.java`, `PhantomCombatKnowledgeManifest.java` и `PhantomCombatKnowledgeRun.java`. В `test/java/org/l2jmobius/gameserver/phantoms` это `combat/PhantomCombatRuntime043Checks.java`, `player/PhantomPickup109Checks.java`, `player/PhantomBasicAttackNative041Checks.java` и `player/PhantomLinked042Fixture.java`. Десятый путь — этот отчёт. Дополнительных `AGENTS.md` в целевых деревьях Java и тестов не найдено.

- Mojibake-маркеры в изменённых файлах и инструкции кандидата проверены. Совпадений нет.
- Escaped Cyrillic и XML escaped Cyrillic в изменённых файлах и инструкции кандидата проверены. Совпадений нет.

### Git

Git разрешён D1 и D6 пакета. Проверка использовала `git rev-parse HEAD <baseline>^{commit}`, `git rev-parse <ref>:<путь>`, `git symbolic-ref --short HEAD`, `git worktree list`, `git status --short --branch`, `git ls-tree -r --name-only <baseline> -- <task paths>`, `git merge-base --is-ancestor <042 parent> <baseline>`, `git diff --stat <042 parent> <baseline> --` и `git diff --name-status <036> <baseline> -- <scripts>`. Скрипт измерен через `git hash-object -- <Summon.java>` и `git hash-object --no-filters -- <Summon.java>`. Shadow — распаковка потока `git archive --format=tar <baseline> L2J_Mobius_CT_2.6_HighFive`. Исходный blob 036 извлечён побайтно через Git.

Сетевой preflight использовал `git fetch --no-tags origin refs/heads/feature/phantom-world` и `git ls-remote --exit-code origin refs/heads/feature/phantom-world`. Для публикации применяются `git -c core.whitespace=cr-at-eol diff --check -- <scope>`, `git add -- <scope>`, `git -c core.whitespace=cr-at-eol diff --cached --check -- <scope>`, `git commit --only -m "Prepare Phantom combat V2 runtime readiness (043)" -- <scope>`, `git diff --name-only <baseline> HEAD --`, `git push origin HEAD:refs/heads/feature/phantom-world` и независимый повтор `git ls-remote --exit-code origin refs/heads/feature/phantom-world`. В scope ровно десять перечисленных путей.

Суммарный счётчик Goal превысил ориентир пакета в 350 тыс. В него вошли параллельные проверки, вывод поиска скрытых деревьев при уточнении пути пакета и итерации сборки и диагностики. После поиска чтение ограничено исходниками scope, а сборки переиспользуют один shadow.
