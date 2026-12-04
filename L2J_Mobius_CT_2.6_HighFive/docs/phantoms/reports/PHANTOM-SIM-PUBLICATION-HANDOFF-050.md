# PHANTOM-SIM-PUBLICATION-HANDOFF-050

5 декабря 2026, EET. Baseline `2f66603613b6c9d381c930dae44006d75cc1bdff`, ветка `feature/phantom-world`. Код и тесты 050 закреплены в `4b50d279546cb6aec995c91c89256375782d8568`.

**Итог — `DEPLOYED / LIVE_NOT_OBSERVED`.** Bartz загрузил полный SIM v3 курса 049. В минутном естественном окне применения совета не наблюдалось.

## D1 / K0–K1. Курс и его публикация

Сверены восемь файлов по манифесту задачи, свежий GitHub ref, локальный HEAD и ancestry. Дерево Java baseline побайтово соответствует дереву установленного `2b2da1905c3d47c23d12a5d0452899c5898a488b`. Сборка использовала отслеживаемые входы из baseline и точный список файлов 050. Локальные `VillageMaster.java`, `ClanMember.java`, Studio и входные пакеты остались под прежним владельцем.

Первый штатный trainer Status уже показывал `COMPLETE / COURSE_COMPLETE`, `pending=false`, worker `36112` закрыт. Курс стартовал в `2026-12-04T21:22:51.992Z`, terminal status записан в `2026-12-04T22:24:04.658889400Z`. Пройдены все 4 155 фикстур, непроецированных 0. 526 736 новых одиночных и 768 унаследованных блоков дали 527 504 блока публикации. 151 488 linked-блоков остались отдельными. Текущий legacy corpus сохранил 57 952 пары и 102 311 SIM receipts. Trainer проверялся только чтением Status, манифестов и точных хешей.

| Аттестация | SHA-256 |
|---|---|
| План | `aae279f39345879ab79b235ae9d3bfaffe590a8d39b4554fb8aad7dbbdeea914` |
| Исходный input | `46e6d54f2d5c7597e93c3ee152e2e491afd61b84a920d832a41c073957ad491b` |
| Trainer 049/2 | `0983057ecbc40f3d750d7d14c87242f4b0d36f82dae0393adbc6244c67971bfe` |
| Lineage trainer | `c097b3bc994d488448b244136d34c0e102c5e00e8fa521b2853426b6dc4762b7` |
| Текущий stock | `1e1abfdd8989efe187541430a564b75c05a71aab165f41274b686bd5b77b2aae` |
| Cutoff | `caffc9910146aac3035bf5f29a23666fb64f955f0b6d8bb9f688b4612b055d85` |
| Proof checkpoint | `46abb4f5b2183a3bd757f6bd6d006eb3ae28e685917a43663133455cb75fa1dd` |
| Bootstrap v2 | `6080957c5b6caebe3b48ce31e48b3072434f6a07773dcd619593290861d356e7` |
| Принятый v3 | `c22fe167d789d3487327562f6fc7d0886aa5a22c670e8a8becb6260c984b1676` |

`Confirm-Inputs -CurrentStock` переиспользован в режиме чтения. Совпали инвентарь и хеши текущего и закреплённого stock, исходный manifest и пять runner-артефактов. У активного поколения дополнительно сверены `artifacts.tsv`, `upgrade.json` и оба сменных JAR. 76 классов закреплённой боевой модели побайтово совпали с финальным GS JAR. Новый consumer независимо проверил копию фактического terminal JSON и immutable v3 размером 69 894 байта. Подтверждены 423 точных квалифицированных диапазона.

## D2 / K2. Допуск и восстановление

При `phantom.combat.sim049.follow=OFF` действуют прежние варианты `OFF`, `SHADOW` и `ADVISE` с фиксированным SHA. Параметр `FOLLOW,<plan>,<input>,<artifact>,<startedUtc>` задаёт один заранее аттестованный план, а stock берётся из существующего pin. Публикация по этому разрешению применяется при очередном checkpoint того же GS. Новому плану нужны собственные операторские pins. Допуск проверяет максимум 64 КиБ UTF-8, типы и уникальность ключей, полное завершение курса, метаданные proof и число строк. Экспорт читается по каноническому SHA-пути с проверкой содержимого, версии, политики и привязок.

Checkpoint проверяет метаданные с периодом от минуты. Кандидат с неизменным объявлением остаётся тем же объектом. Детерминированно повреждённый экспорт повторно не читается. Для временных ошибок предусмотрено до трёх попыток с интервалом не менее пяти минут. Тот же утверждённый план после принятия закрепляет один immutable SHA. Указатель на другой файл, незавершённый курс, отсутствие строк и неверные привязки оставляют прежнее пригодное поколение. Малый дескриптор `learned/combat-v2/sim049-last-good-<plan>.tsv` записывается атомарно владельцем NATIVE checkpoint. На холодном старте файл и публикация проверяются заново, даже если producer status отсутствует или сообщает о ходе курса.

Окно `fresh()` остаётся семь суток от исходного старта курса. По истечении срока для этого поколения используется обычное планирование, а доказательство сохраняется. При новом допуске оператору нужно заново сверить текущий stock по `Confirm-Inputs -CurrentStock`, совместимость классов модели и политику wire. 050 не меняет время старта в артефакте и не продлевает срок автоматически.

## D3 / K3–K4. Нативный допуск и телеметрия

Захват тактики сохраняет исходные ограничения HP, MP, объекта оружия, ранга, отката навыка, выстрелов, эффектов, владельца, spawn и utility gap. При смене публикации ранний выбор из предыдущего поколения отклоняется. Непосредственный допуск атаки, её штатного продления или каста и обмен публикации используют неблокирующие стороны одного замка. Checkpoint переносит обмен на следующий проход при занятом допуске. Боевая сторона пропускает устаревшую попытку, оставляя обычному планированию возможность пересчитать выбор. Отдельный writer, повторный учёт обучения и операции чтения с диска на боевом пути не добавлены.

В `runtime-status.json` видны bootstrap и выбранный SHA, план, proof, ревизия, время загрузки, число открытий и состояние FOLLOW. Счётчики за boot и за активное поколение учитывают обычные оценки, быстрый префильтр, точный контекст, диапазон, action policy, отсутствие исходного действия, совпадение выбора, допуск, utility, риск, срок планирования, выбор и отправку. Промах префильтра завершает SIM-ветку до нативной проекции. `SUBMITTED` означает передачу команды нативному коду. Для production-метрики подтверждённого SIM-урона требуется причинная квитанция конкретной команды. Контролируемый тест такую квитанцию получил отдельно.

## D4 / K2–K5. Проверки кандидата

JDK `25.0.4.101`, Ant `1.10.17`. Финальный `ant -f <shadow>/build.xml jar compile-tests` вернул 0, OwnerConfig 38/38. Финальный JAR `1241f496c12fe137171b38bfc567623b373cd75977dbbbf4064075bfb44838ff`, 13 860 087 байт. Полная DB-backed `verify` не запускалась.

| Проверка | Результат |
|---|---|
| `PhantomSimPublication050Checks producer` | Exit 0. Проверена копия фактического producer status и v3. Экспорт открыт один раз. |
| `PhantomSimPublication050Checks` | Exit 0. Один advisor загрузил реальный v2, затем fixture v3. Обмен отложен внутри допущенного вызова. Устаревший callback не вызван. Проверены откаты указателя, подмена, дубликат ключа, незавершённый курс, повреждение, истечение срока, bounded retry и восстановление после пропажи статуса. |
| `PhantomSimMatchedCourse049Checks` | Exit 0. 3 559 сцен, 14 236 диапазонов, 64 действия, 5 007 763 байта. Открытие 101,889 мс, поток выделил 105 879 864 байта при открытии. 200 000 пар запросов к префильтру и точному индексу, среднее 1 191 нс. Это разовый локальный замер аллокаций и времени, без оценки retained heap. |
| `PhantomMatchedOpening049Checks`, `PhantomTacticalCombat023Checks` | Exit 0 для обоих. Сохранены utility и native legality, обычное продление атаки прошло прежнюю проверку допуска. |
| `PhantomPickup109Checks native049-replay` | Exit 0 на финальном JAR. Реальный v2 witness class 4 / lv22 / item 2499 / NPC 18320. OFF и SHADOW выбрали skill 3, ADVISE — обычную атаку. После перехода на тестовый v3 старый выбор отклонён, новый легальный выбор получил нативную квитанцию `sequence=1`, `spawn=1`, `217 HP`. |

Первый RED показал отсутствие контракта FOLLOW в установленном baseline. Промежуточный Ant выявил необработанный `IOException` при создании генератора. Отдельный fixture-прогон выявил неинициализированный stock root, после чего проверка использовала штатный DB-free stock loader. Независимое ревью выявило окно между проверкой поколения и выполнением команды, неограниченные повторные открытия и смешение истечения срока со сменой поколения. Эти случаи включены в итоговый прогон.

## D5 / K6. GS-only переход и естественное наблюдение

Штатный `STOPGS.cmd` подтвердил STORE и сброс знаний GS `35112`. Установлены четыре проверенных файла, затем один `STARTGS.cmd` вывел GS `28160` на порт 7777. `STATUS.cmd` подтвердил код `4b50d279546cb6aec995c91c89256375782d8568`. LS `20212` и SQL `20424` на `127.0.0.1:33331` сохранили PID и времена старта. Закрытый worker 049 сохранил terminal status и исходные pins.

| Новый файл | SHA-256 |
|---|---|
| `dist/libs/GameServer.jar` | `1241f496c12fe137171b38bfc567623b373cd75977dbbbf4064075bfb44838ff` |
| `dist/BUILD_INFO.json` | `f9f739a7c32e2966d0991984882fca5efbf49e03e19713732a4996b06075ddab` |
| `dist/game/java.cfg` | `bde4ed1e76f2561867cc1b2599baf0125bd27a69afa2b2d04e5299f7f047d798` |
| Операторский `config-hashes.json` | `16a0596e4f44e19b283d76530d8cf5d644f14ae44e3c6e888853694e56786c59` |

Read-only census до и после подтвердил 5 000 READY, 24 INCONSISTENT и 200 durable shops. Профиль 7 совпал по `INCONSISTENT`, rev9441, online0, lastAccess1795560939093, lv13, EXP141343, SP6875, HP272, MP280 и SHA фонового компонента `00bd631a0a523c9bc4bd835444ac94e4b3adf826e5d39bb0dc3f9a1c5d6dfbbb`. Итоговый снимок зафиксировал 128 обычных фантомов плюс 32 dedicated scouts `ALWAYS`, физический лимит 160, heap 12 GiB, очередь пути 0 и 203 Geo-файла. Совпали 20 проверенных защищённых файлов, в том числе LS, QoL, rate и owner configs, WIP и trainer pins. Действующие learned-данные продолжили работу под штатными владельцами. Запросы census были read-only и ограничены Bartz33331.

В `01:13:19.232 EET` checkpoint нового GS загрузил настоящий `c22fe167…`, `ADVISE / VERIFIED`, revision 1, 423 диапазона. Last-good записан в 493 байта с SHA-256 `5472c330ffdcacd07b2832b0b2e6610fd31859b3db3b2f45b2fea18043809aea`. NATIVE V2 сохранил lineage `6d74966b-f42a-48e3-b03f-f1ef20e1620d`, на новом boot `5da52770-effd-4697-9c02-916f680ff175` очередь и pending равны 0, native receipts 255, V1 revision 2630.

В следующем естественном минутном окне открытий экспорта осталось 1, revision осталась 1. Счётчики boot и поколения совпали. `ORDINARY=10`, `PREFILTER_MISS=9`, `INELIGIBLE_OPENING=1`, `PREFILTER_MATCH=0`, `EXACT_QUERY=0`, `SELECTED=0`, `SUBMITTED=0`. Фактический live hot-переход между двумя SIM-поколениями в одном JVM не проводился. Он проверен отдельно в том же advisor и в контролируемом нативном replay. Подтверждённый живой результат — загрузка настоящего v3 новым GS и сохранение этого объекта на следующем checkpoint.

## D6 / K7. Scope, публикация и уборка

Итоговые gates `K0–K5 PASS`, `K6 DEPLOYED / LIVE_NOT_OBSERVED`, `K7 PASS` при подтверждении отдельным remote readback. Основные точки интеграции — `PhantomSimPublicationFollow`, `PhantomNativeCombatAdvisor`, `PhantomCombatKnowledgeShadow`, `PhantomSimTactics` и `PhantomTacticalDecision`. Дополнительно проверены и адресно изменены `PhantomVisibleAutoPlay`, `AutoPlayTaskManager` и `AutoUseTaskManager`, поскольку прежняя проверка поколения завершалась до фактического вызова. Вместе с тремя тестами и этим отчётом это ограниченное исключение на 12 путей одной серверной задачи. Scoped `AGENTS.md` в High Five не найден. Ближайшие аналоги — checkpoint NATIVE, атомарная запись runtime status и native A/B 049. Частный JSON parser `TrainingStore` не использован из-за другой схемы и ограниченной проверки дубликатов. Для 050 сохранена узкая грамматика sealed producer.

Git использован по `LIVE_AND_GIT.md`. Read-only этап использовал `git symbolic-ref --short HEAD`, `git rev-parse HEAD`, `git status --short --untracked-files=normal`, scoped `git status --short -- <пути>` и `git status --porcelain --untracked-files=no [-- <пути>]`, `git worktree list --porcelain`, `git fetch origin feature/phantom-world`, `git ls-remote --exit-code origin refs/heads/feature/phantom-world`, `git merge-base --is-ancestor` для baseline и HEAD/origin, scoped `git ls-tree` и `git archive --format=tar <baseline> -- <входы сборки>` в физический shadow. Ревью использовало `git diff <baseline> -- <четыре Java-пути>`, scope — `git diff --stat -- <пути>` и `git -c core.whitespace=cr-at-eol diff [--cached] --check -- <пути>`. Публикуются только два scoped commit через `git add -- <пути>`, `git commit --only -m <сообщение> -- <пути>`, проверку `git diff-tree --no-commit-id --name-only -r HEAD` и обычный `git push origin HEAD:refs/heads/feature/phantom-world`. Отдельный `git ls-remote --exit-code origin refs/heads/feature/phantom-world` сохраняет точный конечный ref в `evidence/remote-readback.txt` рядом с точкой отката.

- Mojibake-маркеры в изменённых файлах проверены, совпадений нет.
- Escaped Cyrillic в изменённых файлах проверен отдельным поиском, совпадений нет.

Откат — `D:/Backups/PhantomWorld/PHANTOM-SIM-PUBLICATION-HANDOFF-050/g050-01`. Сохранены и проверены исходные GS JAR, BUILD_INFO, java.cfg и `.phantom-local/owner-play-002/operator/config-hashes.json`. `SHA256SUMS.tsv` и `RESTORE.md` задают адресное восстановление четырёх файлов через штатный GS STOP/START с подтверждением STORE. SQL, LoginServer, trainer, Geo и learned в откат не входят. Откат не понадобился.

Scratch — `D:/Temp/Codex/PhantomWorld/PHANTOM-SIM-PUBLICATION-HANDOFF-050/g050-01`. Удалён только собственный run после проверок ownership, канонического пути, ссылок, тестовых процессов и открытых writers. Очищены 13 957 файлов сборки, fixture и промежуточных проверок, 311 728 969 байт. В backup осталось около 13,9 МБ, включая четыре rollback-файла и компактные доказательства сборки, census, STORE, нового GS, естественного окна и readback Git. Тестовых процессов и cleanup-блокеров нет. Живые GS 28160, LS 20212 и SQL33331 20424 оставлены работать. 051 не начат.
