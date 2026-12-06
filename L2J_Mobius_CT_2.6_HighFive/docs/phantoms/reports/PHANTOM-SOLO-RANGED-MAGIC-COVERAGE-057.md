# PHANTOM-SOLO-RANGED-MAGIC-COVERAGE-057

Итог `FULL_IMPLEMENTED_TERMINAL`. Bartz закончил конечный курс, а тот же GS принял его approved FOLLOW с 1 073 опубликованными строками.

## D1 / K0. Исходное состояние Bartz и карта 056

Локальный `feature/phantom-world` и независимый `git ls-remote --exit-code origin refs/heads/feature/phantom-world` после `git fetch origin` совпали на `119bc5a55c5f114d06a626c59d7488e4ed264f30`. `git merge-base --is-ancestor` вернул 0. Пакет 057 прочитан в `L2J_Mobius_CT_2.6_HighFive/docs/phantoms/tasks`. Использованы корневые AGENTS и README, статус и workflow Phantom World, SOURCE_MAP, правила пакета и поставки, применимые отчёты 049 и 051–056. Основные аналоги — 055 для фаз оплаты и квитанций, 056 для курса и FOLLOW, 052/054 для reviewed compatibility.

Первый `BartzCombatTraining056.ps1 Status -RuntimeRoot $dist` подтвердил естественный `COURSE_COMPLETE` от 6 декабря 2026 в 05:47 EET и отсутствие живого writer 056. Вызов `Verify -RuntimeRoot $dist -ApprovedPlan 08a121a8673938e9a3533944ea6881d8f2360364b9bf81d8d84f8fdc1f953075` вернул 0 и подтвердил 20 396 закрытых ячеек, 1 294 976 matched blocks, 1 226 863 charged blocks и 855 строк индекса. Terminal `68f3a20553acf6bf0112e2c1533bda6adf97ca1b9be0dfc37160c83532f163f9`, индекс `e4fec3c75e5019da1407d7c20bfbd6956b640a06ccafee47ccc73b4ac55d9cc0`. В живом runtime 049/054/055/056 уже показывали VERIFIED с 423/1520/14/855 строками.

Исходный курс и карта дают 4 271 уникальную пару в 103 профессиях. Для 2 655 пар найдены ячейка или унаследованный ключ 056, у 1 616 пар такого ключа нет. В 056 закрыто 20 396 ячеек, унаследовано 20 закрытых ключей 055. Свежий demand фиксирует точный наблюдавшийся рецепт и частоту. Пример — class 18 level 8, weapon 2369, NPC 18342, 47 наблюдений. Остаток и флаги зарядов в demand обозначаются `UNKNOWN_STOCK_FLAGS`.

`dist/STATUS.cmd` подтвердил GS 33636, LS 34224 и MariaDB 19068 на 127.0.0.1:33331. UTC ticks 639321176710441279, 639321087506012215 и 639320775902546959 соответственно. Census `BartzNightCensus.java ... safety049` в READ ONLY snapshot подтвердил 5 000 READY, 24 INCONSISTENT, 200 durable shop owners, профиль 7 с rev 9441 и исходным SHA фона `00bd631a0a523c9bc4bd835444ac94e4b3adf826e5d39bb0dc3f9a1c5d6dfbbb`. Зафиксированы 128 ordinary, 32 scouts, cap 160, heap 12 ГиБ, очередь 0, new_proven 520. Манифест SHA 203 Geo-регионов `071074bbfd4aaf7f03dc795cdc7cc58e6b03009635ba788e1c68adad6f0e7d25`.

## D2 / K1. Механика и допуск 057

Новая версия `solo-direct-ranged-magic-reserve/057/1` использует имеющиеся stock skill ranks, фазовый резерв 055 и общий scalar rollout. Обычный выстрел учитывает семейство, штатный слот и grade боеприпаса, запас и MP, попадание, крит, время удара и reuse. Стрела или болт расходуется и при промахе. Остатки 1–31 различаются, запас от 32 эквивалентен на горизонте не более 32 действий. Неподтверждённый боезапас, неоднозначный стек, случайная скидка MP или SS и случайный Skill Mastery дают адресный отказ. Лук применяет настройку дистанционного множителя после первого целочисленного усечения, арбалет сохраняет свою формулу.

Прямая магия проверяет собственную геометрию каста и радиус эффекта, известный ранг, условия экипировки, MP и reuse. Изолированный magic-only рецепт разрешает две реальные альтернативы без обычного удара. При единственном действии регистрируется `ONLY_ONE_LEGAL_ACTION`. Расчёт BOW/CROSSBOW и прямой магии сохраняет порядок штатного разброса и округления. Живой ключ обычной атаки учитывает текущий порог попадания, включая ночь. Вероятность критического и частично или полностью неудачного каста сохраняется. Нативные списания, эффекты и награды выполняются исходными владельцами.

Точный ключ включает классовый уровень, экипировку, NPC, ранги, геометрию, ресурсные полосы, ammo и фазы SS/SPS/BSS. При применении перепроверяются владелец, поколение, цель, гео, ресурс и инвентарь. Свежие рецепты сняты на вариантах «оружие» и «оружие с боеприпасом». Дополнительные варианты брони арбалетчика остаются явно ограничены узким stock envelope.

## D2 / K2. Совместимость неизменённого 056

Кандидат GS `7cf03b17396c688c228fd9189e586526e35d5227271a52943f0f5d428551c61e`. SHA game-code `b6240cffa94dc1294b6f297f14b203e97b3aba94da6fd7a3d12e091da09c1c08`, reviewed pin `1dc222082eb1c4e71871db65d89bd312d7bcba6f4be4e95d8faa0a22a472bafe`. 056 проверяет оригинальные manifest, runner, core и stock, затем связывает их с действительно загруженным кандидатом через reviewed descriptor.

Старый и новый JAR прочитали все 855 исходных строк с одинаковым witness `c7e5e4b7fb0080d89d2c1008dc067712718de9b4402478ddc67837386870296e`. Вторая нативная JVM проверила 64 ячейки и 17 строк отдельного курса исходного runner 056. Совпали 128 детерминированных сравнений 056 и 48 сравнений 049. Фазы 055 и отказы при неверном pin, чужом JAR, плане и подмене исторического manifest прошли. SHA исходных artifacts/core/publication/last-good включены в холодную сверку. Позднее утверждение 057 использует самостоятельный pin.

## D3 / K3. Конечный runner и FOLLOW

DB-free курс 057 с pin `33c5909eec596d89aabbdb52c7bc0214c5cad7ef7c1d8f63be86094b506f3dd2` закрыл 64 ячейки и 4 096 matched blocks. Получено 3 635 charged blocks, 3 PREFERRED, 13 EQUIVALENT, 48 BUDGET_INCONCLUSIVE. Graceful Stop на 17 закрытых ячейках и Resume сохранили launch SHA `91455e762a4863809a0513bbf5ece92401c8f7eaf7423ea4b4d5bf78a0d8e003` и абсолютный дедлайн. Холодная проверка, повтор на четырёх workers и чтение из уже ожидавшей JVM совпали по результатам всех ячеек и опубликованным строкам. Terminal первой линии `f44aff62495084a52ccfdae04ff917a278ef1b6773929b1345cc7917539c20be`, индекс `34efd4afdde78e37987efd7060b0b2d7a27931383e7d50ff814e0d083aed26fd`.

Курс имеет отдельные manifest, plan, launch, ledger, terminal и FOLLOW. Производственные пределы — 4–6 workers, 24 часа, 65 536 новых ячеек, 4 194 304 matched blocks, 128 МиБ с резервом публикации и единым writer. Публикация сохраняет точный закрытый префикс при остановке по пределу. Исходный план 056 не перезаписывается.

Production `Prepare -StageProduction` занял 25,9 с. Отдельный холодный `Verify -StageProduction` вернул 0. Утверждённый SHA плана `a5c690806cd1dbf02eece146cf8ed2e341a0355433974143070bb9c6daea7ec5`, карта `cc9a0ab9faae41b1ae2f6718ce1fda940f051460bd11c990e1e73237ee8d906b`, manifest `52600940382031d7e61576abdde5b62e483e15458a2cee204e3f4abf3b4bcc27`, demand `6405417904c51b35a09932d43c80e74fd6c3b5546d5332b6a98d3338e013795c`. Source commit плана `39cc26fb59a23d4c265a24b06c4d9448dbd7dc9e`. Зафиксированы 7 080 ячеек и 453 120 блоков при полном бюджете. В плане 802 `GAP_BREADTH`, 1 717 `BREADTH` и 4 561 `VARIATION`.

В карте 4 271 строка `L`, 3 203 точных подходящих рецепта `R` и 69 597 записей причин `G`. Контексты доступны для 1 865 пар, включая 327 исходных пробелов 056. BOW охватывает 1 865 пар на уровнях 1–85, CROSSBOW — 398 на 20–82, magic-only — 256 на 20–82. Категории пересекаются. Среди ячеек 3 644 SS, 1 221 SPS, 1 278 BSS и 937 SS+BSS. Запланированы 69 полос HP1/MP0 и 7 011 HP1/MP1. Отдельная строка `R` сохраняет оружие, grade, NPC и его уровень, дистанцию и ammo, доступные нативные действия и ранги.

Без допустимого представительного рецепта осталось 2 406 пар, включая 1 289 пробелов 056. У 133 из этих пар хотя бы один рецепт сообщил `ONLY_ONE_LEGAL_ACTION`, среди исходных пробелов таких пар 24. У 785 оставшихся пробелов зафиксировано менее двух действий на точном уровне NPC, у 1 024 нет подходящего нижнего NPC в ограниченном диапазоне. Эти признаки пересекаются. Отдельно записаны отсутствие прямого ранга или допустимой экипировки, ресурсные и range-ограничения, вычислительные и stock-отказы. При поиске сценария для пробела 056 перебирается до двух соседних нижних уровней NPC в диапазоне ±8. Актёр, его grade, реальный ранг и цель исходного demand сохраняют точные значения. Например, для Elven Mage 25 уровня 8 проверены Bow 13, Arrow 17, NPC 20005 уровня 7 и Wind Strike 1177:3. Числа плана обозначают допущенные сценарии. Объём обученных и квалифицированных результатов определяется отдельными checkpoint.

## D4 / K4. Нативные контроли

| Действие | Учтённые ресурсы | Изменение HP |
| --- | --- | --- |
| BOW, Short Bow 13 | Arrow 17 с 3 до 0, SS с 4 до 0, точное списание MP проверено на каждом выстреле | 48,0 |
| CROSSBOW, Field Gun 9212 | Bolt 9633 с 3 до 0, SS с 12 до 0, точное списание MP проверено на каждом выстреле | 468,5 |
| SPS, Wind Strike 1177:5 | SPS с 2 до 1 и до 0, расход 15 MP, подтверждён следующий заряд | 86,0 |
| BSS, Wind Strike 1177:5 | BSS с 2 до 1 и до 0, расход 15 MP, подтверждён следующий заряд | 141,0 |

Магические контроли прошли при 300 единицах, за пределами обычного удара. При измерении MP отделены два нативных списания от тика регенерации. Контрольные прогоны с промахом подтвердили расход боеприпаса и удержание заряда SS до попадания. Из проверенного FOLLOW выбран ряд 13, действие 0. Штатные dispatch и receipt подтвердили `NATIVE057_APPLIED` при `sameChoice=true` и потерю 460,0 HP. В NATIVE051 совпали нативные эффекты и обработка поздней отмены заряда. Штатная фоновая инициализация отдельных служб в DB-free JVM сообщала об отсутствующем JDBC pool. Подключений эта JVM не открывала.

На финальном JAR прошли штатные DB-free A/B 049, 054 и 055. OFF и SHADOW выбрали Power Strike, ADVISE исполнил обычный удар. 049 подтвердил потерю 211 HP, 054 — 42 HP и SS 4→3, 055 — 31 HP и отдельные оплаты SS 2→1→0. В 054 первый проход остановился на перепроверке дедлайна и контекста, точный повтор подтвердил нативную квитанцию. В 055 повтор взял MP1 из запечатанного сценария. Для 056 в репозитории есть холодная и тёплая проверка FOLLOW и общая с 055 нативная ветвь оплаты. Отдельный DB-free A/B entry point 056 отсутствует.

## D5 / K5. Изолированная сборка

JDK 25.0.4.1, Ant `jar`, `compile-tests`, `combat-trainer`, exit 0 в физическом shadow. Допуск профиля прошёл 38 правил. `jar --validate --file` для GS, LS и trainer вернул 0. SHA финального trainer `018a8d44175b294d2e1d16e7b288ea6aab76d0dac02acd4c4dc425e26f4f154c`. Отрицательный `guard-build-paths` с выходом за пределы build в собственный scratch вернул 1 до сборки.

Сборка прочитала зависимости из live libs, а выход направлен в `r057a/build/dist/libs`. До и после сборок совпали защищённые SHA GS `97db0c698d33ae0f6d5d77df3202c95216e7c48973a1bb5ddf04a3b646cd8ef1`, LS `e30a5cae1536134d5f266fd91cdea1da4bfd9df5002431a16ac0ea9bb9a4b501` и BUILD_INFO `b346d8b920e6e1d2d983fb7866ce74b0847176dfd60f5ec594bcd054b7fe4e10`.

Первый shadow потребовал штатного Apply для публичного `config/Interface.ini`. Compile-tests выявил пять связанных untracked WIP тестов 109. Их копии исключены из shadow. `VillageMaster.java` и `ClanMember.java` в shadow сверены с baseline blob, рабочие файлы владельца сохранены. Полный `ant verify` с DB targets не запускался.

Startup JFR показал около 300 мс ожидания публикации иконок эффектов и статуса на каждом приватном актёре. Изменение использует штатное снятие эффектов без исходящих пакетов только у приватных stock-актёров 057. Проверка drain сохранена. После изменения 64 строки ограниченного плана и SHA карты `6d794b308a5dd335e3dcbad24d26fb5622e5ed3eaa90184789f606e8a498599b` совпали с контрольным прогоном, время подготовки составило 14 с.

## D5 / K6. Переход Bartz и запуск 057

Штатный `dist/STOPGS.cmd` вернул 0 и подтвердил `STORE` и knowledge flush для GS 33636. После STORE установлены только GS JAR, reviewed descriptor, runner с immutable plan/map и метаданные. `dist/STARTGS.cmd` и `dist/STATUS.cmd` вернули 0. Новый GS PID 5340, UTC ticks 639321581007298667, boot `550ae76e-de9e-402f-9520-76fc929e4ae7`, порт 7777. LS 34224 и MariaDB 19068 на 33331 сохранили исходные UTC ticks и слушатели. SHA `game/java.cfg` `b021b2bd0ee030ce8a9d82901ecb9841c00373e7c755b0551ae42cf9b81c7d1a`, operator pins `83698feb5b6232a6096a4d012969708bed6c4689460662ecba625962c68459c6`, BUILD_INFO `75a159ece79b3bbb00324f47c7559c2b6cc24387bb981302c568f975ae4b7559`.

Тёплая проверка подтвердила `VERIFIED` для 049/054/055/056 и 423/1 520/14/855 строк соответственно. Сверены SHA прежних plan, publication, terminal, index, runner manifest и last-good 056. NATIVE сохранил lineage `6d74966b-f42a-48e3-b03f-f1ef20e1620d`, V1 revision 3156 и 674 native receipts перед запуском 057. Совпали SHA всех 203 Geo-регионов. `BartzNightCensus.java … safety049` через READ ONLY snapshot подтвердил исходный профиль 7, 5 000 READY, 24 INCONSISTENT и 200 durable shop owners. Целевая популяция 128 обычных и 32 скаута, физический cap 160, heap 12 ГиБ и очередь пути 0.

На новом GS установлен `FOLLOW:a5c690806cd1dbf02eece146cf8ed2e341a0355433974143070bb9c6daea7ec5` с начальным состоянием `WAITING_FOR_APPROVED_COURSE`. Штатная команда `BartzCombatTraining057.ps1 Start -RuntimeRoot $dist -ApprovedPlan a5c690806cd1dbf02eece146cf8ed2e341a0355433974143070bb9c6daea7ec5 -Workers 4 -MaximumWorkers 6` вернула 0. Координатор BelowNormal PID 1300, UTC ticks 639321582472421736, начал работу 6 декабря 2026 в 14:50:47 EET. Абсолютный дедлайн 7 декабря в 14:50:47 EET. При первом Geo-подтверждении штатный guard перешёл в `RUNNING/HEALTHY`. В наблюдении после запуска были заняты 128 обычных слотов и 32 слота скаутов, очередь пути 0, получены четыре свежих Geo-подтверждения.

| Снимок 6 декабря, EET | Ячеек / блоков / charged / квалифицированных | Проверенный SHA сегмента |
| --- | --- | --- |
| 14:55:53 | 4 903 / 295 792 / 272 663 / 938 | `00306.tsv` → `d0dcc382a0eeff1ae9d437e02fd1bb822e2240ebea0d905783da1cead71a5fa4` |
| 14:55:58 | 4 919 / 296 576 / 273 427 / 942 | `00307.tsv` → `9d01e074496aaa05d5744d0c341449e0b1bd6f43ecc2f5b689852afe18777d63` |

Оба снимка получены при пяти активных workers, оценка ETA 135 и 136 с. Курс естественно достиг `COURSE_COMPLETE` в 14:56 EET. Закрыто 7 080 ячеек и 425 712 matched blocks, из них 371 148 charged. Исходы — 1 232 PREFERRED, 3 272 EQUIVALENT, 2 576 BUDGET_INCONCLUSIVE. В verified индекс вошли 1 073 строки. Финальный ETA 0, worker завершился сам. Отдельный `BartzCombatTraining057.ps1 Verify -RuntimeRoot $dist -ApprovedPlan a5c690806cd1dbf02eece146cf8ed2e341a0355433974143070bb9c6daea7ec5` вернул 0 и подтвердил весь terminal. При shutdown DB-free verifier выдал предупреждение о незапущенном scheduled pool после успешного Verify.

Launch SHA `a600e7e2e37e82cb38e0c34d80bc1660493f5b1141f37620314cc2ba3d5836e2`, terminal `e57522026f32aa35777fa8f5a80c3cce2b81dd263cbdc8b9925977ec2f565015`, declaration `3948953cb80a7b19b528eea19849e9c13865257af6da8f4deba988bd9217285e`, index `3d208a3d0720bee90facdc3eb530f61dffa3dd8ad01ed0786dc543429b582a44`, last-good `231655e28802cf049c7f182a00eecb70b4407d0c48a87ae44554f6c44107320e`. Тот же GS показал `VERIFIED` с 1 073 строками в 14:56:53 EET. При тёплой проверке NATIVE сохранял 674 квитанции и V1 revision 3156. У естественных открытий 057 на Bartz итог `LIVE_NOT_OBSERVED`.

## D6 / K7. Scope публикации

Ветка `feature/phantom-world`. Исходники закреплены четырьмя последовательными scoped commit.

- `0d23e33a38ac44012d9e3fcac8b3d2d3dc3fe3f7` — основной код, тесты и trainer.
- `e86f46bc23566b27bba94483e652d8caff2d86bc` — очистка приватных актёров и фиксация точного native receipt.
- `187425924c692642aeeab11a3cb18c19e9488dec` — размер sealed карты и stock XP в нативном контроле.
- `39cc26fb59a23d4c265a24b06c4d9448dbd7dc9e` — проверяемые нижние NPC для пробелов 056. Этот SHA закреплён в production плане и BUILD_INFO.

Применены `git fetch origin`, `git ls-remote --exit-code origin refs/heads/feature/phantom-world`, `git rev-parse HEAD`, `git rev-parse --abbrev-ref HEAD`, `git merge-base --is-ancestor 119bc5a55c5f114d06a626c59d7488e4ed264f30 HEAD`, `git status --short`, `git diff -- <точные пути>`, `git diff --name-only 119bc5a55c5f114d06a626c59d7488e4ed264f30 HEAD`, `git -c core.whitespace=cr-at-eol diff --check -- <точные пути>`, `git -c core.whitespace=cr-at-eol diff --cached --check -- <точные пути>`, `git add -- <точные пути>` и `git commit --only -m <сообщение> -- <точные пути>`. Команда публикации `git push origin HEAD:refs/heads/feature/phantom-world`, команда независимой проверки `git ls-remote --exit-code origin refs/heads/feature/phantom-world`. Scope включает 28 исходных файлов и этот отчёт. Живые конфигурации, fixtures, WIP, JAR и learned исключены из commit.

Точный список исходных файлов и их размеры в байтах доступны по путям внутри модуля High Five. Всего 841 277 байт исходных файлов.

| Каталог относительно модуля | Файлы и размеры |
| --- | --- |
| `java/org/l2jmobius/gameserver/model/actor` | `PlayerNativeEvidence.java` (85 521) |
| `java/org/l2jmobius/gameserver/model/stats` | `Formulas.java` (79 645) |
| `java/org/l2jmobius/gameserver/phantoms/combat` | `PhantomCombatExperience.java` (46 549), `PhantomCombatScalarTraining.java` (30 587), `PhantomDirectCombat057.java` (14 517), `PhantomNativeCombatAdvisor.java` (24 052), `PhantomPaidCombatProjection.java` (27 527), `PhantomPaidSimAdvisor.java` (13 884), `PhantomReserveCompatibility057.java` (5 228), `PhantomReserveCourse056.java` (24 654), `PhantomReserveShots055.java` (9 299), `PhantomShotSimIndex.java` (31 556), `PhantomSimCompatibility052.java` (26 215), `PhantomTacticalDecision.java` (108 725) |
| `test/java/org/l2jmobius/gameserver/phantoms/combat` | `PhantomDirectCombat057Checks.java` (6 410), `PhantomReserveCompatibility057Checks.java` (7 799), `PhantomReserveCompatibility057ReviewChecks.java` (5 980), `PhantomReserveCourse057Checks.java` (4 507) |
| `test/java/org/l2jmobius/gameserver/phantoms/player` | `PhantomDirectNative057Checks.java` (16 258), `PhantomPickup109Checks.java` (126 999) |
| `tools/phantom-runtime` | `BartzCombatTraining056.ps1` (17 249), `BartzCombatTraining057.ps1` (678) |
| `tools/phantom-runtime/combat-training/org/l2jmobius/gameserver/phantoms/combat` | `CombatTraining055Supplement.java` (33 487), `CombatTraining056Course.java` (22 331), `CombatTraining057Course.java` (261), `CombatTraining057Plan.java` (37 983), `PhantomShotAwareCombatTraining.java` (13 585) |
| `tools/phantom-runtime/combat-training/org/l2jmobius/gameserver/phantoms/player` | `StockCombatTrainingCapture.java` (19 791) |

- Mojibake-маркеры в изменённых файлах проверены.
- Escaped Cyrillic, включая XML-ссылки, в изменённых файлах проверены.

## Уборка

Scratch — `D:/Temp/Codex/PhantomWorld/PHANTOM-SOLO-RANGED-MAGIC-COVERAGE-057`. Удалено не менее 538 078 554 байт собственных сборок, staging-копий, диагностических запусков, Geo fixtures и тестовых корпусов. Перед удалением проверены канонические пути и маркеры владельцев, отсутствие reparse, процессов и открытых файлов. Временная точка отката из четырёх адресных файлов занимала 14 090 872 байта. Она удалена после проверки terminal и FOLLOW. Каталог задачи в scratch пуст, временных writers и cleanup-блокеров нет. Работа заняла около 87 минут, включая исправление отбора допустимых целей и ожидание штатного Geo guard.

В Bartz оставлено 27 758 558 байт собственных данных 057 в `dist/tools/combat-training-057`, `dist/learned/combat-training-057` и `dist/learned/combat-training-057-follow`. Это runner и журнал курса, план, карта, ledger, terminal, индекс и last-good для восстановления FOLLOW. JAR GS и reviewed descriptor установлены штатно. Активны только штатные GS 5340, LS 34224 и MariaDB 19068 из проверенных процессов. Ни один учебный процесс 057 не остался запущенным. Запреты MAIN3308, Computer Use, Attach, HotSwap, force и прямых SQL writes соблюдены. 058 не начат.
