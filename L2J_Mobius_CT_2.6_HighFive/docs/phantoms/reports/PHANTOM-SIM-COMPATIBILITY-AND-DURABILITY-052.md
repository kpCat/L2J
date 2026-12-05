# PHANTOM-SIM-COMPATIBILITY-AND-DURABILITY-052

**DEPLOYED / LIVE_NOT_OBSERVED** для естественного SIM-применения. Контролируемое совместимое применение и аттестация текущего Bartz подтверждены.

## D1 / K0 — Фактический baseline и курс

Baseline `00483bad7c7ee78e73a57d5ada34d07da52259d8` на `feature/phantom-world`. `git fetch origin`, независимый `ls-remote` и проверка ancestry подтвердили его. Все восемь входных файлов, перечисленных в manifest пакета, совпали по размеру и SHA-256. Рабочее дерево содержало пользовательские правки. Ant использовал один физический shadow от точного Git baseline, в который перенесены только пути 052.

Read-only STATUS подтвердил GS 7388 и LS 26812, SQL 19068 на 127.0.0.1:33331. Время старта UTC ticks для GS, LS и SQL соответственно `639320784114537806`, `639320775938901891`, `639320775902546959`. Установленный 051 JAR — `a8f96c39035abba0fd42a3d116a4243ccf892722d2b6a408f28cd97a04398f5d`. NATIVE ACTIVE/shotAware, boot `c6d8d5c6-7343-462f-9215-73c516399cab`, lineage `6d74966b-f42a-48e3-b03f-f1ef20e1620d`, 430 native receipts и V1 revision 2845 в проверенном checkpoint.

Штатный census `safety049` подтвердил 5 000 READY, 24 INCONSISTENT и 200 durable shops. Профиль 7: INCONSISTENT, revision 9441, online 0, lastAccess 1795560939093, level 13, EXP 141343, SP 6875, HP 272, MP 280, SHA-256 фонового компонента `00bd631a0a523c9bc4bd835444ac94e4b3adf826e5d39bb0dc3f9a1c5d6dfbbb`. Проверены 203 `.l2j`, heap 12 GiB, цель ordinary 128, запрос scouts 32 и потолок 160. Фактический снимок видел 128+31, более поздний 128+32.

Trainer worker 36112 отсутствовал. Фактический курс `COMPLETE / COURSE_COMPLETE`, pending=false, курсор 4 155 из 4 155. Проверены непрерывная цепочка закрытых сегментов, sealed plan и terminal digest. Solo включает 526 736 новых и 768 унаследованных paired blocks. Linked содержит 151 488 blocks. Ledger solo содержит 421 PREFERRED, 5 738 EQUIVALENT, 2 205 BUDGET_INCONCLUSIVE, 5 148 UNSUPPORTED и 12 унаследованных ячеек. Сводка закрытого pilot связывает 12 унаследованных ячеек с 2 PREFERRED, 1 EQUIVALENT и 9 BUDGET_INCONCLUSIVE. Linked отдельно дал 1 704 / 723 / 669 / 0. У unsupported solo указан `NO_MODELED_ALTERNATIVE`.

423 опубликованных ряда охватывают 35 классов, 61 точный уровень, 19 ID оружия и 75 NPC. Частые классы 13 (85), 40 (79), 44 (23), 41 (22), 0 (17). Частые уровни 21 (26), 76 (20), 74 (19), 56 (17), 6 (16). Оружие SWORD 371, BOW 25, BLUNT 13, RAPIER 10, DAGGER 4. Частые предметы 7884 (92), 2499 (86), 4027 (79), 78 (58). На уровни 1–15 приходится 71 опубликованный ряд. У Bartz READY уровни 1–15, а среди 128 сохранённых online чаще всего встречались class25/level6 (12), class25/level5 (11), class49/level5 (6), class49/level6 (5) и class10/level6 (5). Для этих пяти class/level в опубликованном v3 нет qualified rows. Census показывает состав популяции. Спрос в конкретной сцене измеряется отдельным счётчиком боевых запросов.

## D2 / K1–K2 — Срок допуска и доказательство

Старый путь сохраняет семисуточное окно. Для одного разрешённого FOLLOW 049 текущий GS проверяет stock, загруженные классы и закрытую цепочку вне боевого тика. Пины в коде связывают точное поколение, full-course plan, старые input/artifact, cutoff, terminal, timestamp и число рядов. Формат публикации и дескриптора 050 сохранены.

| Вход | SHA-256 |
|---|---|
| Immutable v3, 69 894 байта | `c22fe167d789d3487327562f6fc7d0886aa5a22c670e8a8becb6260c984b1676` |
| Plan | `aae279f39345879ab79b235ae9d3bfaffe590a8d39b4554fb8aad7dbbdeea914` |
| Original input | `46e6d54f2d5c7597e93c3ee152e2e491afd61b84a920d832a41c073957ad491b` |
| Active artifact | `0983057ecbc40f3d750d7d14c87242f4b0d36f82dae0393adbc6244c67971bfe` |
| Stock manifest rows | `1e1abfdd8989efe187541430a564b75c05a71aab165f41274b686bd5b77b2aae` |
| Legacy cutoff | `caffc9910146aac3035bf5f29a23666fb64f955f0b6d8bb9f688b4612b055d85` |
| Terminal proof | `46abb4f5b2183a3bd757f6bd6d006eb3ae28e685917a43663133455cb75fa1dd` |
| Проверенные семейства загруженной политики | `611eaec74473f9d2166c11663506227128ce6b3ed5cca4f11720bfd2a9d5618e` |
| Прочие классы и транзитивные зависимости того же GS JAR | `cb0bd1f8ea969c1af68c7e06d871d92709906c71093235a6de4b9e9be8e5cb4d` |

Семейства scalar, generator, loadout, capability, context, authority, background, Formulas и stock chooser сверяются по байтам с sealed TrainerCore. Для изменившихся Player, Creature, Skill и decision/projection проверены отличия. В Player учёт чтения shot оставляет то же логическое значение, в Creature и Skill менялись пути записи уже совершившегося native hit/effect. Допуск SIM требует uncharged/effect-free context. После ревью сверка привязана к реальным datapack и рабочему каталогу GS. Отпечаток охватывает весь набор классов JAR, кроме класса проверки, который сам содержит ожидаемый отпечаток. Будущий JAR требует проверки совместимости нового бинарника с тем же курсом. Операторский reload отзывает аттестацию до проверенного запуска GS.

Холодный дескриптор хранится на прежнем имени. Незавершённая запись остаётся в отдельном соседнем каталоге `combat-v2-sim-follow`. Strict V2 продолжает отклонять чужое имя внутри своего корня. RED на 051 увидел временное имя в strict V2, GREEN на 052 увидел только готовый дескриптор. Cold на остановленной копии NATIVE051 с 20 фактическими квитанциями подтвердил одинаковую lineage на 051 и 052, сохранность исходного дескриптора и отказ постороннему имени. Живой writer.lock оставался у GS.

## D3 / K3 — Точное и совместимое сопоставление

Сначала ищется полная исходная сцена и диапазон ресурсов. Совместимый индекс сохраняет класс, уровень, экипировку, NPC и его характеристики, обе сводки эффектов, порядок и идентичность действий, штатный opening и диапазоны HP/MP. Единственная нормализованная координата — дистанция внутри законного melee range и того же 25-юнитового диапазона наблюдения. Source distance остаётся в результате lookup. Связанные, заряженные, с эффектами и ranged сцены используют прежний допуск. Несогласие в закрытом ledger ведёт к stock fallback. Унаследованная ячейка без непосредственно подтверждённого terminal verdict остаётся exact-only для alias-проверки.

На реальном v3 lookup подтвердил 393 ряда с альтернативной дистанцией. На исходном stock-fixture сняты реальные проекции в 8 и 12 юнитах. При одинаковых seed для каждого contender совпали исходы, HP/MP, тайминги, действия, наблюдения и случайные попадания. Положение за melee range отвергнуто штатным захватом. Допуск нового opening сохраняет текущую native legality, бюджеты, utility fence, повторную проекцию и generation lease.

Контролируемый native replay class4/level22/item2499/NPC18320 работал на исходном v3 и штатных HP 610, MP 209 и HP цели 541. OFF и SHADOW выбрали skill 3. ADVISE на дистанции 12 выбрал обычный удар. Финальная нативная квитанция sequence 1, spawn 1 подтвердила потерю цели 193 HP. Зафиксирован один `COMPATIBLE_APPLIED` и исходная дистанция 8 в checkpoint. Первый реальный контроль class0/level5/item4027/NPC20120 прошёл совместимый lookup, а штатный utility gate отказал 63 раза. Выбор тестового ряда ограничился тремя проверенными сценами из выборки v3.

## D4 / K4 — Как читать спрос

`ORDINARY` считает обычные попытки, дошедшие до SIM. `PREFILTER_MISS` разбит по первому отсутствующему измерению class/level/gear/target/band в квалифицированном экспорте. Один из восьми промахов префильтра или lookup получает обезличенный диагностический ключ. Для выбранного промаха префильтра bounded probe проверяет stock eligibility при доступном бюджете. До 128 ключей на поколение, отдельно считаются overflow и contention. Ключ содержит digest сцены и порядковых действий, когда удалось получить полную проекцию. Это позволяет свериться с закрытым ledger вместе с точным HP/MP band. Неизвестная ячейка остаётся UNKNOWN. Последний совместимый hit фиксирует исходную дистанцию и хеш строки доказательства.

`EXACT_QUERY` — входы в lookup, каждый начинается с exact. Exact и compatible имеют отдельные hit/same choice/qualified/selected/submitted/applied. Applied требует фактическую положительную native HP-квитанцию, связанную с допущенным открытием. До 052 наблюдались 1 237 ordinary, 1 233 prefix miss, 4 ineligible opening, 0 exact queries. В этом окне NATIVE requested=1, hit/qualified/applied=0. Эти данные не дают причин для автоматического следующего курса.

После поставки 58 естественных ordinary запросов дали 35 CLASS_MISS и 23 LEVEL_MISS. Из восьми выборочных попыток пять class49 против NPC 18342 не дали поддерживаемой проекции. В том числе class49/level6/item7 встретился трижды, class49/level4/item2368 дважды. Две попытки class31/level4 и class0/level4 отказаны из-за AUTO_SHOTS. Одна class25/level7/item6/NPC18342 остановилась по BUDGET. Потери выборки и переполнение равны нулю. В окне не было проекции с полным ключом для точного соединения с ledger. Поэтому итог ячейки для этих сцен UNKNOWN. Основанием для следующего решения о конечном курсе станут повторяемые законные проекции в этих class/level и их сверка с ledger.

## D5 / K5–K6 — Сборка, проверки и Bartz

JDK 25.0.4.101, Ant 1.10.17. Изолированный `ant -f <shadow>/build.xml jar compile-tests` прошёл с exit 0. OwnerProfile — 38 правил. `jar --validate` вернул 0. Проверенный GameServer.jar — `ef0ef9e865ff6685ccff3e17fde71552eade41a35effce2a9b85ca9da0180dda`, исходники `1e7771d3703f3d6b32c495f070ff230f2641fde3`.

| Focused gate | Результат |
|---|---|
| 052 K1 и cold 8-го дня | Exit 0. Историческое начало `2026-12-04T21:22:51.992Z` и 423 ряда совпали. Отличающийся runtime-класс `CreatureStat`, другой путь загруженного datapack/CWD, изменённый stock manifest и чужое поколение отказаны. |
| 050 staging, FOLLOW и 051 strict V2 | Exit 0. Зафиксированы cold last-good, v2→v3 без смены JVM, отсутствие повторного открытия принятого поколения, отказ чужому имени, неизменность lineage на тестовой копии и отказ старому dispatch после смены поколения. |
| 049 max-wire | Exit 0. 3 559 сцен, 14 236 диапазонов, 64 contenders, 5 007 763 байта, 200 000 пар prefix+lookup. |
| 052 paired и native receipt | Exit 0. Stock 8/12, отрицательный случай вне range, exact-first, source proof, действия/rank policy, target stats, класс/уровень/оружие/эффекты и ambiguity. Проверен один compatible native applied. |
| NATIVE051 | Exit 0. 20 фактических receipts, 16 BSS calibration rows, cold V2 и отдельная NATIVE калибровка. |

Промежуточные причины повторов: превышение прежнего лимита обхода в scripts tree (19 269 элементов при 2 694 sealed файлах во всех деревьях), устаревшая копия одного файла в shadow, занятый живым GS V2 writer.lock, неверный изолированный Geo tile, неверный CWD для 050 script compilation, повторное использование каталога отрицательного disk-budget теста. Ревью выявило необходимость подтвердить CWD и транзитивные классы и улучшить диагностику промахов lookup. Повторы ограничены этими проверками в том же shadow. Полная DB-backed verify и тренировка не запускались.

K6 прошёл одним GS-only переходом. Штатный STOPGS подтвердил STORE и `knowledgeSaved=true` для GS 7388. Установлены только GameServer.jar и BUILD_INFO. STARTGS и STATUS подтвердили GS 25924 (UTC ticks `639320906832013617`), зарегистрированный на 7777. LS 26812 и SQL33331 19068 сохранили исходные времена старта. Проверены 17 защищённых SHA до и после, включая java.cfg, operator config pins, LoginServer.jar, owner/rate/QoL и trainer pins, course, immutable v3 и last-good, а также чужие WIP. После запуска census снова подтвердил 5 000 READY, 24 INCONSISTENT, 200 durable shops и точное состояние профиля 7. GS загрузил 203 Geo-региона. DEDICATED/ALWAYS, ordinary 128, requested scouts 32, cap 160 и heap 12 GiB остались действующими. В естественном окне зафиксированы 128+32, а итоговый census сопровождал снимок 128+30 при запросе 32.

Новый checkpoint восстановил тот же c22fe167… из last-good за одно открытие. `ADVISE / VERIFIED_STOCK_MODEL_POLICY_052`, 423 ряда. NATIVE остался ACTIVE с shotAware=true и той же lineage, boot `ebc2405d-2f0a-4101-9981-6412c8481304`, native receipts 431→434 и V1 revision 2848. Естественное окно заняло 383 секунды с начала перехода. Между двумя принятыми checkpoint с 20:06:23 до 20:10:20 EET прошли 236 секунд. Дельты exact/compatible hit, qualified, selected, submitted и applied равны нулю. Разбор фактических промахов дан в D4.

| Файл | После перехода |
|---|---|
| GameServer.jar | `ef0ef9e865ff6685ccff3e17fde71552eade41a35effce2a9b85ca9da0180dda` |
| BUILD_INFO.json | `97f95af6922af8d9f4992a04ec3962345f5b6f21c35693d994d325ab409d3b82` |
| game/java.cfg | `1ca6019e488622e6c7878363db36dd2f261b613d0483c40ff32aa1678ed22938` |
| operator config-hashes.json | `c579bd942693b4e9165353e0ea0513a8b9d306abb826b540a85aafe15e29d032` |

Адресная точка восстановления `D:/Backups/PhantomWorld/PHANTOM-SIM-COMPATIBILITY-AND-DURABILITY-052/g052-gs` содержит исходные GameServer.jar (SHA `a8f96c39035abba0fd42a3d116a4243ccf892722d2b6a408f28cd97a04398f5d`) и BUILD_INFO.json (SHA `ee83c77a4e98da32c6191307828aa352a549d65fd93b6e50eccbf3955ef1d468`), проверку SHA, инструкцию восстановления, срез preflight и postflight. Cold-проверка 051 и 052 прошла на одной закрытой копии V2 с оборванным соседним staging. Откат не потребовался.

## D6 / K7 — Scope, публикация и уборка

Scope продукта составил 12 путей. В production затронуты `AdminCommandHandler`, `PhantomCombatExperience`, `PhantomCombatKnowledgeShadow`, `PhantomCombatMatchedProjection`, `PhantomNativeCombatAdvisor`, `PhantomSimCompatibility052`, `PhantomSimPublicationFollow`, `PhantomSimTactics` и `PhantomTacticalDecision`. Focused runner — `PhantomSimCompatibility052Checks`, `PhantomSimPublication050Checks`, `PhantomMatchedNative049Checks`. Отчёт добавлен отдельным scope-коммитом. Входной пакет расположен под docs High Five, его файлы оставлены исходными. Прочитаны корневые и модульные правила, контракты проекта, SOURCE_MAP пакета, локальные FOLLOW 050, strict V2/NATIVE 051 и stock replay 049.

Для аудита использованы `git symbolic-ref --short HEAD`, `git rev-parse HEAD`, `git rev-parse refs/remotes/origin/feature/phantom-world`, `git status --short` и адресные варианты `git status --short --untracked-files=normal -- <пути>` / `git status --short --untracked-files=no -- <исходники и конфиги>`, `git worktree list`, `git merge-base --is-ancestor 00483bad7c7ee78e73a57d5ada34d07da52259d8 HEAD`, `git fetch origin`, `git ls-remote --exit-code origin refs/heads/feature/phantom-world`. Shadow получен командой `git archive --format=tar --output=<scratch>/source.tar 00483bad7c7ee78e73a57d5ada34d07da52259d8 L2J_Mobius_CT_2.6_HighFive`. Read-only ревью использовало `git diff 00483bad7c7ee78e73a57d5ada34d07da52259d8 -- <точные пути>`.

Для публикации использованы `git -c core.whitespace=cr-at-eol diff --check -- <точные пути>`, `git add -- <точные пути>`, `git -c core.whitespace=cr-at-eol diff --cached --check -- <точные пути>`, `git commit --only -m "Verify durable compatibility for the approved SIM course" -- <12 путей>`, `git commit --only -m "Report SIM compatibility and Bartz verification" -- <этот отчёт>`, `git diff-tree --no-commit-id --name-only -r <SHA>`. Публикация использует `git push origin HEAD:refs/heads/feature/phantom-world`. Результат независимого `git ls-remote --exit-code origin refs/heads/feature/phantom-world` сохраняется в `git-readback.txt` рядом с точкой отката.

- Mojibake-маркеры в изменённых файлах проверены. Совпадений нет.
- Escaped Cyrillic в изменённых файлах проверен отдельно. Совпадений нет.

Scratch `D:/Temp/Codex/PhantomWorld/PHANTOM-SIM-COMPATIBILITY-AND-DURABILITY-052/g052-01` удалён целиком после сверки точного пути, маркера, ссылок, процессов и writer-lock. Удалено 92 556 файлов, 1 492 987 578 байт. Временный tar размером 1 357 598 720 байт удалён отдельно сразу после извлечения. В адресной точке сохранено около 14,07 МБ для отката и компактных результатов. Активных тестовых процессов и cleanup-блокеров нет. На Bartz оставлены работать GS 25924, LS 26812 и SQL33331 19068.

На срезе после live gate учтены 565 421 токен и 3 325 секунд. Оценка пакета превышена из-за повторов после диагностики stock/CWD, пересборки после ревью и проверок реальной квитанции, class corpus и холодного развёртывания. Learn/Export/Upgrade, MAIN3308, Computer Use, Attach, HotSwap и force не использованы. 053 не начат.
