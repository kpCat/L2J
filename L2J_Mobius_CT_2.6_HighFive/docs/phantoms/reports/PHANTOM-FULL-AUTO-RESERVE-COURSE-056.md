# PHANTOM-FULL-AUTO-RESERVE-COURSE-056

**FULL_IMPLEMENTED_LAUNCHED. Курс RUNNING, Bartz FOLLOW WAITING_FOR_APPROVED_COURSE.**

## D1 / K0. Baseline и фактический спрос

Проверены корневые и модульные правила, README, применимые разделы master plan, workflow, стандарт пакета, правила эффективности и выпуска, отчёты 053–055 и 12 основных владельцев из `READ_SET.md`. Восемь файлов пакета внутри High Five совпали с длинами и SHA-256 из манифеста. Ближайшие аналоги — stock capture и adaptive race 055, finite ledger и health 053, off-tick FOLLOW 050. Изолированный Ant shadow исключил пользовательские правки `VillageMaster.java` и `ClanMember.java`. Пользовательский WIP не входил в сборку или scope публикации.

`git fetch origin` и независимый `git ls-remote` подтвердили baseline `68054ece0bdc691e140f4fac2e62e4cc8bbed410` в `feature/phantom-world`. Штатный STATUS подтвердил GS 34804, LS 34224 и PLAY MariaDB 19068 на 127.0.0.1:33331. GS/LS имели UTC ticks 639321128923136667/639321087506012215. До сборки GS SHA `14886f88e31f9d95bbe858f2e30d5cbe4e5f45ced3a070e2edf6e020ff533a82`, LS SHA `e30a5cae1536134d5f266fd91cdea1da4bfd9df5002431a16ac0ea9bb9a4b501`, BUILD_INFO SHA `3456df1884d805740cb5e659a9567b38cb2ddda5c14637b8a1e7eedb08b86b25`. Геоданные содержали 203 файла регионов. Целевые 128 ordinary и 32 dedicated scouts сохраняли общий cap 160, режим DEDICATED и heap 12 ГиБ.

Read-only `safety049` подтвердил 5 000 READY, 24 INCONSISTENT и 200 durable shop owners. Профиль 7 сохранил rev 9441, online 0, level 13, EXP 141343, SP 6875, HP 272, MP 280, lastAccess 1795560939093 и SHA фона `00bd631a0a523c9bc4bd835444ac94e4b3adf826e5d39bb0dc3f9a1c5d6dfbbb`. Отдельный read-only срез в 03:08 EET показал уровни 1–16 у 5 000 READY и 128 online на уровнях 2–12. На уровнях 2 и 3 было 1 606 и 1 068 READY. На уровнях 4–8 было соответственно 558, 527, 412, 298 и 342. В свежем префиксе 049 наблюдалось 22 рецепта. У них были фактические полосы HP/MP, а причина `AUTO_SHOTS` обозначала активное поведение. Точный остаток, предзаряд и флаги отдельных каналов из этой выборки неизвестны.

Рабочие 049, 054 и 055 находились в VERIFIED с 423, 1 520 и 14 строками. Sealed 053 подтвердил 7 769 завершённых слотов, 2 172 080 парных блоков, 1 071 253 блока с заряженным попаданием, терминал `b5870f9f9970bd231b56937554ad86025c11d43ce481d0b728709622a2c9185b` и публикацию `03d0d5b5e9f75fadaa13d2876b45aa16a83859c6833b941fdb4033b150e6496d`. Из 6 820 захватов первичный фильтр области 055 выделил 3 557 разных stock-рецептов на 2 653 точных парах класс/уровень. Законный знаменатель 053 содержит 4 271 пару и 103 профессии.

## D2 / K1. План и происхождение ячеек

Сначала планируются рецепты свежего спроса с приоритетом уровней 1–15, затем по одному представительному контексту на точную законную пару при допустимой механике. Последними идут варианты предзаряда, auto без подготовки, конечного запаса, SPS/BSS, смешанных каналов и полосы MP0. Полоса HP0 находится за текущей границей допуска. Источник 053 подтверждает stock-факты независимо от прежнего результата обучения. Новые рецепты спроса получают отдельное происхождение. Контексты вне модели перечисляются в покрытии плана.

Историческое доказательство 055 имеет SHA `127e0dd59bafc8aad0aeadc9c07f6d858bbd2f7015f3666e5cd05615e86620dc`. Все 20 закрытых точных ключей исключаются из нового обучения с сохранением ссылки на исход. У 18 исходов 055 был статус PREFERRED, из них 14 имели квалифицированное попадание победителя. Два оставались BUDGET_INCONCLUSIVE.

Оригинальный sealed runner переснял 3 557 рецептов. Из фактической выборки планировщик подтвердил 19 пригодных рецептов, включая допустимые независимые stock-захваты. Отдельный файл спроса сохраняет наблюдавшиеся полосы и отметку `UNKNOWN_STOCK_FLAGS`. Количества, подготовка и варианты расхода в новых ячейках заданы моделью с проверкой нативного предмета.

Полный план Bartz имеет SHA `08a121a8673938e9a3533944ea6881d8f2360364b9bf81d8d84f8fdc1f953075`, trainer artifact SHA `00a5b4a880bb41adb1c1dd45f9e6b78be4c60c96f213f196e8d55650af49db1d`, stock SHA `1e1abfdd8989efe187541430a564b75c05a71aab165f41274b686bd5b77b2aae`. Из 4 271 законной пары план покрывает 2 655, и 1 616 имеют причину отсутствия поддерживаемого оружия или прямой альтернативы. В 20 396 новых ячейках 17 приоритетных, 2 639 представительских и 17 740 вариантов. Для HP/MP 1/1 предусмотрена 17 741 ячейка, для 1/0 — 2 655. В плане 19 466 SS, по 310 SPS и BSS и по 155 смешанных SS+SPS и SS+BSS. Перечень содержит 46 208 позиций действий и максимум 1 305 344 парных блока. На момент верификации в learned было 101 579 281 байт, включая план и карту покрытия. Новые trainer-файлы занимали 15 352 997 байт. Резерв публикации составляет 33 МиБ.

## D3 / K2. Тренировщик и границы курса

Отдельный процесс арендует writer lock, проверяет sealed stock и артефакт, записывает закрытые ячейки сегментами до 16. SHA запуска и SHA плана образуют начальный хеш ledger. Resume с существующими сегментами без исходного запуска отклоняется. Повтор запуска сохраняет исходный абсолютный deadline. Пределы курса — 36 часов, 8 000 000 новых парных блоков, 120 000 ячеек и 256 МиБ для старых и новых данных с резервом публикации. Worker начинает с четырёх вычислителей, допускает до шести по текущему health и использует BelowNormal.

DB-free план `fb69dc011831e2a81a11f47f7b1939532fd5ab6d635ebdd0ebbdf7b2b4e64e46` ограничен 64 новыми ячейками. Штатный Stop закрыл 21 ячейку и 1 344 блока, включая 1 279 заряженных и 12 квалифицированных исходов. Отдельный Verify прочитал этот checkpoint холодным процессом. Start с тремя вычислителями подхватил сохранённую цепочку и прежний дедлайн `2026-12-07T13:11:23.504Z`.

Тестовый курс завершился с 64 закрытыми ячейками, 4 096 блоками и 17 квалифицированными строками. Terminal SHA `e021742151bed426e7e232b7d8d22eceb5018be86e20f9a4c37965f8f7052bb0`. Повторный холодный Verify подтвердил терминал. SHA launch остался прежним. Этот запуск использовал реальные stock-захваты, его отдельный plan pin не допускается на Bartz.

## D4 / K3–K4. Автоматический FOLLOW

GS получает конкретный SHA плана через `-Dphantom.combat.sim056=FOLLOW:<sha>`. До терминальной декларации consumer ожидает курс. При её появлении off-tick проверка связывает курс с точным планом, launch, stock, исходными 053/055, артефактом, моделью и замкнутой цепочкой сегментов. Квалификация требует превосходства победителя над всеми исходными альтернативами по сохранённым парным итогам и заряженного попадания победителя. Индекс сверяется с этими результатами до публикации декларации. Lease и допуск нативного исполнения переиспользуют маршрут 055. Конфликт результатов возвращает штатный выбор. Допустимое поколение закрепляется отдельным last-good descriptor.

Независимое ревью выявило разрыв между объявленной квалификацией и парными фактами, возможность сбросить дедлайн при потере launch, ограничение 16-битного ordinal и публикацию декларации до cold verify. В 056 добавлены компактные парные итоги и маска попаданий, привязка ledger к launch, 32-битный ordinal и проверка до публикации. Форматы 054/055 сохраняют прежние ограничения. Объём реализации ограничен тринадцатью исходными и тестовыми файлами 056.

Один наблюдатель в тестовой JVM дождался настоящего terminal и принял 17 строк. Проверки подтвердили неизменность принятого поколения, exact lookup, отказ при чужом SHA, изменённом порядке действий и формально корректном неподтверждённом парном сравнении. Индекс с ordinal 65 536 прошёл холодное чтение. Контроль сохранённого пути 055 на финальном GS подтвердил OFF/SHADOW с умением 3 и ADVISE с обычным ударом 0. Нативный удар снял 32 HP. Receipt SS 1835 зафиксировал `2 → 1 → 0`, изменённые запас и auto-флаг были отклонены.

## D5 / K5–K6. Проверки и Bartz

Изолированная цель `verify056` последовательно выполнила Ant `jar`, `compile-tests` и `combat-trainer`, exit 0. Три JAR прошли `jar --validate`. Отрицательный `guard-build-paths` с выходом за пределы build завершился ожидаемым exit 1 до компиляции. Рабочие GS, LS и BUILD_INFO сохранили исходные хеши. Подтверждены адаптивная гонка 049, исходный no-shot replay 049 с 48 сравнениями и SHA `a3338c5b17ba53c8f3807ee8cf251f6cb03198bedf1e0bd4eb76a2ea7917f15f`, форматы 054/055 и все 14 фактических строк 055. Изолированная нативная проверка 055 прошла для SS, SPS и BSS с одним фактическим Geo-регионом 20_18. Контроль NATIVE051/V1/V2 вернул exit 0, в данном A/B `applied=false`. JDBC pool в фикстурах не инициализировался.

Код кандидата `c8f66f3c444b2150c08972ca4a6f603b0cc43a1b`, GS JAR SHA `97db0c698d33ae0f6d5d77df3202c95216e7c48973a1bb5ddf04a3b646cd8ef1`, game-code SHA `c5811d5a07f9d23048e3f87dfafbc09d818f5034d2c89322893176ceb4b44bed`, новый reviewed pin `b51b492d926e07444c4d9199f9de944f40501c191822cb850501f27c20c0468c`. Хеши исторической и текущей closure модели совпали с 055. Старые timestamps, parity 049 и терминал 053 сохранены в reviewed manifest.

`STOPGS.cmd` подтвердил STORE и сброс знаний для GS 34804, exit 0. `STARTGS.cmd` и `STATUS.cmd` подтвердили GS 33636, UTC ticks 639321176710441279, порт 7777, boot `d83fd056-15b0-46a2-9ba8-d7c3e702d283`. LS 34224 и PLAY MariaDB 19068 сохранили UTC ticks 639321087506012215 и 639320775902546959. Из 24 контрольных SHA 20 совпали, четыре штатно изменились при установке. Новый BUILD_INFO имеет SHA `b346d8b920e6e1d2d983fb7866ce74b0847176dfd60f5ec594bcd054b7fe4e10`, `java.cfg` — `aad9ea97bfe2df64d7eb7f335296d7b990e6f6af221f1894aed71ada7581eb02`, operator config pins — `89a49334ba81c0e9eaaf3e7bbe867225f04a24cbdc9a99aedc926bead7e071c2`. Все 203 региона Geo сохранили SHA. Повторный read-only census подтвердил 5 000 READY, 24 INCONSISTENT, 200 durable shop owners и идентичный профиль 7.

До запуска worker 049/054/055 подтвердили VERIFIED с 423/1 520/14 строками. NATIVE shotAware был активен с 553 receipts, V1 revision 2999 и прежней lineage `6d74966b-f42a-48e3-b03f-f1ef20e1620d`. 056 сообщил `WAITING_FOR_APPROVED_COURSE` с точным SHA плана. Start создал самостоятельный BelowNormal worker PID 17400 с четырьмя стартовыми вычислителями и максимумом шесть. Исходный launch SHA `f0a8c5f9989aec98e5784cfcea84c5c0bf1612e070a4fdc9f1998f51912cb2e1`, старт 6 декабря в 03:36:21 EET, deadline 7 декабря в 15:36:21 EET.

Первый опрос зафиксировал `WAITING_HEALTH`: после перезапуска скауты уже двигались, `new_proven` оставался равен нулю. Штатный guard пропустил вычисления после первого нового подтверждённого Geo-ребра. Затем статус был RUNNING/HEALTHY на шести вычислителях. В двух последовательных снимках SHA сегмента на диске совпал с опубликованным checkpoint.

| Время EET | Сегмент | Закрытые ячейки | Блоки | Заряженные блоки | Квалифицированные |
|---|---:|---:|---:|---:|---:|
| 03:40:40 | 00012.tsv | 208 | 13 312 | 13 217 | 27 |
| 03:40:45 | 00013.tsv | 224 | 14 336 | 14 241 | 27 |

SHA сегментов `2a655308cbd87fd8bf4731708796ebd15206e82ee3b115f552ca2d8d2515e68a` и `5aa32b2b91c990ce554549aa81fa150c370bfbcddeebe6473253bec5b8bfc0bd`. Во втором снимке оставалось 20 172 ячейки. Скорость 54,3 блока/с, ранняя ETA 6 ч 36 мин. Время зависит от более поздних контекстов и пауз health. Занято 117 929 632 байта при лимите 256 МиБ и резерве 33 МиБ. При физической вместимости 160 были 128 ordinary и 32 dedicated scouts, очередь путей 0.

После запуска курса GS оставался PID 33636 с тем же boot, 049/054/055 сохранили VERIFIED, NATIVE receipts выросли до 554. Квалифицированные строки 056 на checkpoint принадлежат незавершённому курсу. Реальный FOLLOW ожидает terminal. Переход к VERIFIED проверен на DB-free курсе в одной JVM с тем же механизмом чтения. Нативное применение 056 на Bartz имеет статус `LIVE_NOT_OBSERVED`. Оставлен работающий самостоятельный worker.

При финальном Status в 03:42:21 EET курс был RUNNING/HEALTHY на шести вычислителях. Закрыто 432 ячейки и 27 648 блоков, 32 квалифицированных исхода. Осталось 19 964 ячейки. Первое окно проверки начального прогресса вышло по времени, пока новый GS ожидал физического Geo-подтверждения. После него прогресс подтверждён без вмешательства в скаутов или повторного перезапуска.

## Команды оператора

Из корня репозитория в PowerShell 7.4+:

```powershell
$m = (Resolve-Path .\L2J_Mobius_CT_2.6_HighFive).Path
$dist = Join-Path $m 'dist'
$op = Join-Path $m 'tools/phantom-runtime/BartzCombatTraining056.ps1'
$plan = '08a121a8673938e9a3533944ea6881d8f2360364b9bf81d8d84f8fdc1f953075'
pwsh -NoProfile -File $op Status -RuntimeRoot $dist
pwsh -NoProfile -File $op Stop -RuntimeRoot $dist
pwsh -NoProfile -File $op Verify -RuntimeRoot $dist -ApprovedPlan $plan
pwsh -NoProfile -File $op Start -RuntimeRoot $dist -ApprovedPlan $plan -Workers 4 -MaximumWorkers 6
```

Status доступен при работающем writer. Stop сохраняет закрытый префикс. Verify выполняется после штатной остановки или на готовом terminal. Start продолжает тот же курс с закреплённым временем старта и дедлайном. При готовой публикации Start проверяет её и завершает работу.

## D6 / K7. Публикация и уборка

Обычный push коммита `c8f66f3c444b2150c08972ca4a6f603b0cc43a1b` в `feature/phantom-world` вернул exit 0. Независимый `git ls-remote --exit-code origin refs/heads/feature/phantom-world` подтвердил этот SHA. Отчёт публикуется отдельным коммитом, чтобы установленный BUILD_INFO продолжал ссылаться на исходный коммит.

Разрешённые Git-команды для baseline, ancestry и WIP: `git symbolic-ref --short HEAD`, `git rev-parse HEAD`, `git rev-parse HEAD refs/remotes/origin/feature/phantom-world`, `git rev-parse --verify '68054ece0bdc691e140f4fac2e62e4cc8bbed410^{commit}'`, `git worktree list --porcelain`, `git for-each-ref --format='%(refname:short) %(objectname:short)' refs/heads/feature/phantom-world refs/remotes/origin/feature/phantom-world`, `git status --short --untracked-files=normal` и `git status --short -- <точные пути>`, `git merge-base --is-ancestor 68054ece0bdc691e140f4fac2e62e4cc8bbed410 HEAD`, `git fetch origin`, `git ls-remote --exit-code origin refs/heads/feature/phantom-world`. Обратный `git diff --no-color -R -- <VillageMaster.java и ClanMember.java>` и `git diff --numstat -- <те же пути>` использованы для сборочного shadow. Reviewer читал `git diff -- <точные пути реализации 056>`.

Для публикации применены `git -c core.whitespace=cr-at-eol diff --check -- <точные пути>`, `git add -- <точные пути>`, `git -c core.whitespace=cr-at-eol diff --cached --check -- <точные пути>`, `git diff --cached --name-only -- <точные пути>`, `git commit --only -m <subject> -- <точные пути>`, `git diff-tree --no-commit-id --name-only -r HEAD` и `git push origin HEAD:refs/heads/feature/phantom-world`. Scope исходного коммита содержит ровно 13 проверенных файлов. JAR, runtime-конфигурации, learned, SQL и пользовательский WIP находятся вне коммитов.

Точный scope относительно модуля High Five:

- `java/org/l2jmobius/gameserver/phantoms/combat/` — `PhantomCombatPairedEvidence.java`, `PhantomNativeCombatAdvisor.java`, `PhantomPaidSimAdvisor.java`, `PhantomReserveCourse056.java`, `PhantomShotSimIndex.java`, `PhantomTacticalDecision.java`.
- `tools/phantom-runtime/combat-training/org/l2jmobius/gameserver/phantoms/combat/` — `CombatTraining053Course.java`, `CombatTraining055Supplement.java`, `CombatTraining056Course.java`, `CombatTraining056Plan.java`, `CombatTrainingRace.java`.
- `tools/phantom-runtime/BartzCombatTraining056.ps1` и `test/java/org/l2jmobius/gameserver/phantoms/combat/PhantomReserveCourse056Checks.java`. Публикация отчёта ограничена этим файлом в `docs/phantoms/reports/`.

Удалены два маркированных run-каталога под `D:/Temp/Codex/PhantomWorld/PHANTOM-FULL-AUTO-RESERVE-COURSE-056/`. В `r056a` удалены 13 718 файлов объёмом 309 818 675 байт, в `r056b` — 35 файлов объёмом 16 435 653 байта. Перед удалением сверены канонические пути, маркеры, reparse points, процессы и открытые файлы. Изолированные тестовые процессы завершились. Блокеров уборки scratch нет.

В обычном dist сохранены необходимые для работы и resume `tools/combat-training-056`, `learned/combat-training-056` и каталог подтверждения FOLLOW `learned/combat-training-056-follow`. Активны trainer 17400, GS 33636, LS 34224 и PLAY MariaDB 19068. В `D:/Backups/PhantomWorld/PHANTOM-FULL-AUTO-RESERVE-COURSE-056/r056a` оставлена одна точка отката 055, 14 061 885 байт. Четыре исходных файла сверены по SHA-256, рядом хранятся инструкция и манифест. Для удаления точки требуется отдельное решение владельца.

Работа заняла около 69 минут к оформлению отчёта. Счётчик Goal показал около 544 тыс. токенов. Превышение ориентира пакета связано с раздельной проверкой старого sealed runner, исправлениями по независимому ревью и подтверждением двух checkpoint на живом worker. Запрещённые MAIN3308, Computer Use, Attach, HotSwap, force и SQL writes имеют статус `NOT_RUN`. Работа завершена на 056.

### Mojibake

Mojibake-маркеры в изменённых файлах проверены, совпадений нет.

### Escaped Cyrillic

Escaped Cyrillic и XML escaped Cyrillic в изменённых файлах проверены отдельно, совпадений нет.
