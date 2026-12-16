# PHANTOM-AUTONOMOUS-SKILL-JOURNEYS-073 — повтор похода за навыком

16 декабря 2026, Europe/Chisinau. **PARTIAL / NO_DEPLOY / LIVE_NOT_OBSERVED**. Ветка `kpCat/L2J@feature/phantom-world`.

После временного отказа Decision снова выбирает доступный урок. Проверены реальный MOVE через подтверждённый обход, контакт с Trainer, отмена без траты и обратный WALK к FARM после отказа. **Оплата, повтор после оплаты, сохранённый ранг и фактическое возобновление боя на FARM не доказаны**. Для K5 и части K6 нет безопасного входа в TEST.

## D1 · K0 — исходное состояние и границы

- Корень `D:\Codex\repos\L2J-phantom-world`, модуль M = `L2J_Mobius_CT_2.6_HighFive`. Только `M/dist` остаётся рабочим сервером. Origin `https://github.com/kpCat/L2J` эквивалентен адресу с суффиксом `.git`. HEAD, свежий origin и независимый ls-remote совпали с B = `4ed2f79059193f81edf89aa6d3f950c426313850`.
- GitHub compare от принятой 072 `0cc3358fce4c104511a7edded24c8c821d565ec0` до B дал +2/−0, 10 файлов. История через `ecd1ce587dd09e429b2f755f9689192e0d417745` сохраняет пул, наблюдение и исправления поиска Академии. Предок H = `f2e8a7c33dff37d7409d8b3e741147d5e7595276` подтверждён, diff 12 путей из CONTEXT до B пуст.
- `docs/phantoms/tasks/PHANTOM-AUTONOMOUS-SKILL-JOURNEYS-073/MANIFEST.json` SHA-256 `B04C527FC4209DDC610197B16B8A2221426CE7F3598365E6098D27F2BE7F9DD0`, 8/8 по длине и SHA-256 до и после. Пакет оставлен локально.
- Игра по метаданным обоих Database.ini использует `127.0.0.1:33331/l2jmobiush5_phantom_test_131`. Игровые схемы исключены. 3308 слушал PID 7804. Допущен только `l2j_phantom_test@127.0.0.1:3308/l2jmobiush5_phantom_test`.
- В корне и M отсутствуют `.phantom-local/Database.test.ini` и `.phantom-local/schema-manifest.properties`. Поиск в checkout дал 12 исторических INI, 0 подходящих URL и 0 локальных манифестов. PhantomTestDatabaseGuard/Bootstrap требуют штатные входы и PhantomTestSchemaManifest.requireExact. Подмены, запасных портов, соединений, изменений SQL, DDL, миграций и запуска provisioner не было.
- В 061 у 17/18 онлайн отмечался deadline. По этим агрегатам нельзя установить совпадение с выборкой по SP, направление движения или причину каждого тайм-аута. Профили Bartz не читались.

### Где пропадал повтор

В `PhantomAutonomousLearning.proposal` после проверки привязанного продолжения, компенсации и retry.after стоял отдельный запрет unchangedRouteFailure вне bound. При тех же object/class/index и route.context даже истёкший FAILED с learning.route.deadline отбрасывался до подбора урока. Хеш native-walk2 зависит от knowledge, политики, якоря, класса, индекса и скорости. Прирост SP, ревизия FARM и новое отдельное ребро разведки его сами не меняют.

У наставника submitWalkCorridor обходил learnedPath. Повтор ближайшего подхода без canInteract мог начать попытку заново. Пустой ответ ожидался и при потере заявки. Локальный learning.route.deadline измеряется в монотонных наносекундах в каждом направлении. DEADLINE_EXPIRED относится к работе очереди. Общий learning.native.deadline задан в epoch millis. Бюджет WALK учитывает удвоенную длину по прямой, 5 с на каждые начатые 3000 единиц и 30 с запаса. На поездку отведено от 8 минут по политике с пересчётом на два пути и минуту взаимодействия, максимум 30 минут. STORE приостанавливает активное время, календарный предел 24 ч.

## D2 — повтор и владение

1. Сначала сохраняются право на продолжение и уже разрешённый возврат. Затем retry.after ограничивает персонажа того же класса и индекса при смене ревизии FARM, SP и контекста. Тот же неподдерживаемый класс при неизменном маршруте остаётся закрытым. Временный отказ истекает даже без новых знаний. События разведки не будят все профили.
2. При исходе сохраняется retry.count 0…4. База отказа 4 × 30 с, затем три удвоения по образцу PhantomFarmRouteBackoff. Предел 960 с ограничивает повторные поиски и оставляет конечный срок. Старый FAILED считается одним отказом для того же маршрута, первичная проверка накопившихся старых записей ограничена 8/с на экземпляр. Успех сбрасывает счётчик. Компенсация сохраняет причину и срок. Чтение ничего не продлевает.
3. Точный набор ключей поддерживает старый формат, paused, journey.return и явный skill.learn. Максимум 15 из 16. Запись другого объекта и некорректные ограничения не разрешают действие. Новый старт проверяет действующий root, приоритет подготовки, SOLO, отмену и принадлежность. Во время ожидания без принятого действия FARM свободен.
4. Decision и PhantomGoalStore владеют родителем. Дочернюю learning.intent пишет PhantomAutonomousLearning через ProfileRows, кодек и mutateProfileComponentsAtomically с rowVersion и guardCompletion(SOLO). Конфликт сбрасывает кеш. STORE, executionCheckpoint и возобновление используют прежние границы. Жизнь Player привязана к материализации и её эпохе, шаг удерживает action lease. Повторная проверка после наград и расходов учитывает текущие SP, инвентарь, класс, индекс, состояние и Party. STORE и остановка освобождают свои заявки и MOVE. Yield сохраняет принятый эффект.

## D3 — движение

В существующей очереди submitLearningWalk сначала проверяет прямой ход, затем provenTravelWalk и штатный поиск. Используются направленные подтверждённые рёбра, проверки геометрии, этажа, instance, связок, исключений, дистанции и отмены. Обычный submitWalkCorridor сохраняет семантику. Перед MOVE сверяются позиция, принадлежность и текущая проходимость. Прогресс учитывается отдельно по точкам. Потерянный ответ, истёкший срок, исчерпанный поиск и недоступный учитель различаются. В пределах поездки исключаются до 16 застрявших рёбер, перебираются до 17 подходов и до 3 подходящих наставников с сохранением срока. Career использует прежний путь только для возврата.

## D4 — цена и возврат

В StartingClass/{HumanFighter,ElvenFighter,DarkFighter}.xml классы 0/18/31 открывают Power Strike 3, ранги 1–3 с уровня 5 по 50 SP. В items/02300-02399.xml проверен Squire’s Sword 2369, в skills/00000-00099.xml условие SWORD/BLUNT. Числа примера остались в проверках. На старте и у Trainer сверяются доступный следующий ранг, применимость, предметы и резерв. Для автономного урока сохраняется выбор одного ранга.

Живой Trainer.onAction предшествует PhantomProgressionService.learnClassSkill(CLASS). Проверка отмены учитывает SP с резервом и контакт. Штатный L2jProgressionBackend под блокировкой актёра проверяет учителя, класс и требования. PhantomClassSkillLearningTransaction.executeLocked блокирует строки, атомарно применяет предметы, SP и навык, сверяет результат после COMMIT. При неопределённом результате остаётся штатная сверка и блокировка. Этот код оплаты не изменён.

При уже достигнутом ранге ветка returning идёт домой без новой покупки. SUCCESS/IDEMPOTENT переводят к следующему шагу, где ранг проверяется по Player. Факт прибытия проверяется отдельно. При отказе вдали от поля допускается одна компенсация FAILED с journey.return 1 → 2. В поле сразу ставится 2. При завершении освобождаются demand и ожидание FARM. Для оплаченного ранга это вывод из кода, проверка с холодным чтением ещё нужна.

## D5 — доказательства K1–K6

| Срез | Что наблюдалось |
|---|---|
| K1 PASS | На B реальный поставщик needsOrOwnsAutomaticIntent со старым FAILED learning.route.deadline, одинаковым route.context, объектом 90010901, классом 0, индексом 0, уровнем 5, 150 SP и мечом 2369 дал before=false, after=false, target=-, exit 1. После исправления тот же вход дал false → true и 3:1, exit 0. В расширенной сцене PhantomUtilitySelector и зарегистрированный обработчик при FARM 73/4 профиля 73001 приняли намерение 73/10 после ревизии 9 ровно одной записью даже при повторном тике и вытеснении. |
| K2 PASS | На границе due−1 и due для 120/240/480/960/960 с проверены кодек и срок. До допуска 150 → 151 SP, смена ревизии FARM, холодный кеш, 0 записей и 0 MOVE. Проверены старые и новые ограничения, пауза и восстановление, неверный владелец, неизвестный ключ, счётчик 7 и неподдерживаемый учитель. |
| K3 PASS | Отдельная плоская геоплитка Y=1008, Z=−32, instance 0. Прямое ребро X=1008 → 2064 исключено. До подтверждения поиск дал (2072,1016) → (2064,1008), после PROVEN — (1536,1008) → (2064,1008). Проверены обратное и запрещённое ребро, приоритет свободного прямого пути, отмена, чужая отмена и поздний ответ. Через учебный обработчик зафиксированы назначения MOVE 1536 и 2064, в промежуточном радиусе X=1486 урок не завершился. |
| K4 PASS в изоляции | Остановка через immobilized и сдвиг логического времени на stuckWindow вызвали detour. В X=2018 нет контакта, получен trainer.replan. На следующем подходе разрешено появление Trainer 30010 в X=2176 и подтверждено canInteract. Отдельно перебраны маски альтернатив и сохранение deadline. STORE снял MOVE и demand, после чтения продолжилась та же поездка. Без доступного NPC локальный сдвиг +3 мин дал конечный FAILED со сроком и без MOVE. Career проверен на месте возврата без создания урока. |
| K5 PARTIAL | Штатный выбор 3:1, цена 50 SP, предметов 0. Второй отбор для класса 18 подтвердил требование 150 SP при тестовом резерве 100. В Git резерв 0. Из стартовой точки X=1008 вне радиуса персонаж шёл сам через AI. После спавна координаты игроку не ставились. Подтверждено взаимодействие с Trainer. Оплаченного эпизода и чтения из БД нет. |
| K6 PARTIAL | Отмена после onAction по lastFolkNPC сохранила 150 → 150, ранг отсутствует. Затем в фикстуре отдельно выставлены 149 SP как посторонний расход. При резерве 100 получено learning.lesson.unavailable, 149 → 149, обратный MOVE к 1008, прибытие X=1048, learning.native.failed_returned_to_farm. Всего 4 записи, FAILED и причина сохранены, return=2, повтор закрыт, исполнителя и demand нет. Проверены приоритет подготовки, Party, потеря допуска и несовместимый учитель. Срыв пути после списания и исключение второго списания в SQL остаются NOT_RUN. |

Сценарий использует настоящий Player, headless-сессию, lease, каталог, Trainer, очередь Navigation, AI и MovementTaskManager. Родитель FARM фиксирован, знание о спавне контролируется, SQL отключён через DatabaseFactory.disableForProcess. Rows хранит только сериализованную строку с проверкой версии в памяти. Отсутствие повторной записи намерения и нулевая трата при отказе не доказывают идемпотентность успешного платежа. Длительного обучения и измерений пропускной способности Bartz не было.

### Воспроизведение и стоимость

Один физический shadow S из B и восьми файлов ниже, выход O рядом в собственном каталоге. У Ant сохранены guard-build-paths, owner-config-apply и owner-profile-validate (70 файлов, 0 конфликтов и изменений в последнем прогоне). JDK Temurin 25.0.4.1, Ant 1.10.17, ActiveProcessorCount=3, ANT_OPTS=-Xmx1800m. TEMP и TMP заданы только дочерним процессам. Последовательно в PowerShell 7 с абсолютными путями, новое пустое G внутри своего помеченного run. Для повторения использовать новый run.

```powershell
$S = "$run/HighFive"
$O = "$run/out"
$G = "$run/geoFinal"
Set-Location $S
ant -f "$S/build.xml" "-Dbuild=$O" "-Dant.executor.class=org.apache.tools.ant.helper.SingleCheckExecutor" compile-tests phantom-db-guard-negative-control phantom-schema-freshness-negative-control phantom-decision-core-test phantom-progression-operations-test phantom-navigation-core-test
$cp = "$O/bin;$O/phantom-test/bin;$O/phantom-test/resources;$S/dist/libs/*"
Set-Location "$S/dist/game"
java -cp $cp org.l2jmobius.gameserver.phantoms.background.PhantomFarmRouteBackoffTest
New-Item -Type Directory "$G/HighFive/dist/game"
New-Item -Type File "$G/.geo-fixture"
Set-Location "$G/HighFive/dist/game"
java -Xmx1024m -cp $cp org.l2jmobius.gameserver.phantoms.navigation.PhantomRouteLearningChecks "$G/bank" --geo-fixture
Set-Location "$S/dist/game"
javac -proc:none -encoding UTF-8 -cp $cp -d "$O/phantom-test/bin" data/scripts/handlers/bypass/npc/SupportMagic.java
java -Xmx2304m -cp $cp org.l2jmobius.gameserver.phantoms.player.PhantomSkillJourney073Checks "$G/HighFive/dist/game"
Set-Location $S
ant -f "$S/build.xml" "-Dbuild=$O" jar
```

- Все итоговые команды exit 0. Ant за 39 с, seed 20260725001. Decision 42/42, Progression Operations 38/38, Navigation Core 51/51. Оба отрицательных контроля 1/1, ожидаемый внутренний exit 2, driverLoads=0, connectionAttempts=0. FARM geometryChecks=1/180. Новая сцена использует seed 73001. В отдельном geoFixture нет Doors/Fence, в сцене загружены из Git, предупреждения о зонах без клановых холлов ожидаемы без БД.
- На исходниках B первый Ant exit 1 из-за неполного экспорта EnchantItemData/Groups. После добавления входов compile-tests и оба контроля exit 0, 156 с. Две попытки воспроизведения exit 1 на зависимостях обработчиков и source 8 у ScriptExecutor. Экспортированы скрипты, SupportMagic с новым switch скомпилирован только в тестовый выход. Затем регрессия K1 1 → 0. Первая расширенная сцена exit 1 из-за выключенного pathfinding в pickup-фикстуре. После GeoEngineConfig.load в тестовой JVM три расширения и итоговый прогон exit 0.
- Два зелёных прогона набора Ant при разработке и после точечной правки конца строки, три geoFixture, итоговый FARM exit 0. Полный ant verify 0 запусков по пакету. Один итоговый jar за 44 с, 2560 исходников. SHA-256 `O/dist/libs/GameServer.jar` = `6328692B52DEF12752F34A6486435F6DF7E56514C176C22EFD608DE30AFCF117`. Кандидат удалён с временным деревом. Две сверки SHA-256 восьми файлов, build.xml и 13 защищённых файлов идентичны. Отдельный статический verifier пакетом не задан.

## D6 · K7 — состав, изоляция и выпуск исходников

Изменены только следующие F относительно M. Одна цепочка от Decision до возврата, четыре рабочих файла, четыре проверки и отчёт.

```text
java/org/l2jmobius/gameserver/phantoms/PhantomSystem.java
java/org/l2jmobius/gameserver/phantoms/navigation/PhantomNavigationService.java
java/org/l2jmobius/gameserver/phantoms/progression/PhantomAutonomousLearning.java
java/org/l2jmobius/gameserver/phantoms/progression/L2jPhantomLearningJourney.java
test/java/org/l2jmobius/gameserver/phantoms/navigation/PhantomRouteLearningChecks.java
test/java/org/l2jmobius/gameserver/phantoms/player/PhantomSkillJourney073Checks.java
test/java/org/l2jmobius/gameserver/phantoms/progression/PhantomLearningAlternativesChecks.java
test/java/org/l2jmobius/gameserver/phantoms/progression/PhantomJourney073Scenario.java
docs/phantoms/reports/PHANTOM-AUTONOMOUS-SKILL-JOURNEYS-073.md
```

Начальное чтение — оба AGENTS, README, пакет целиком, мастер-план, CODEX_WORKFLOW_CONTRACT, TASK_PACKAGE_STANDARD, PHANTOM_CODEX_EFFICIENCY_STANDARD, последняя запись статуса 072, начало отчёта 072, строки 24–32 отчёта 061 и три класса из READ_SET. Далее по SOURCE_MAP проверены владельцы пути, транзакция, XML, guard, bootstrap, тесты интеграции и сохранности, build.xml и защита Ant. Отдельного файла паттернов не найдено.

Дополнительные адресные поиски rg и чтение символов (P = java/org/l2jmobius/gameserver/phantoms, T = test/P, R = test/java/org/l2jmobius/tests/phantoms) были нужны по следующим причинам.

- P/decision/PhantomGoalStore и PhantomExecutionHandoffStore.guardCompletion, P/profile/PhantomProfileRepository и PhantomProfileComponent, P/player/PhantomMaterializationService и PhantomMaterializedPlayer — сверить владельцев, версии строк и lease. P/background/PhantomVisibleAutoPlay.releasePreparationYield — освобождение FARM.
- P/navigation/PhantomNavigationProgressTracker.begin/observe, PhantomNavigation{Policy,Request,Route,Result,Point}, PhantomGeoTrainer.initialize — замер отсутствия прогресса, срок, изоляция памяти. В gameserver проверены data/xml/{SkillTreeData,NpcData}, model/actor/{Player,Creature,instance/Trainer}, GeoEngineConfig и действие NpcClick для условий урока, onAction и движения.
- T/player/PhantomPickup109Checks.Managed и loadRecallDatapack, PhantomShutdown103Checks.fixture, PhantomMatchedNative049Checks.equipStock, R/PhantomCombatServerIntegrationSuite — существующие примеры управляемого Player и экипировки. commons/database/DatabaseFactory.disableForProcess, gameserver/scripting/engine/ScriptExecutor, tools/OwnerConfig.ps1, gameserver/config/OwnerProfileVerifier — запрет JDBC и границы тестовой загрузки.

SHA-256 в рабочем M до и после, без чтения содержимого активных банков знаний.

```text
dist\libs\GameServer.jar B761592BFEA373BBB6A97282A96090FABD52473FB5428487AFECBE559FDF48E6
dist\libs\LoginServer.jar E30A5CAE1536134D5F266FD91CDEA1DA4BFD9DF5002431A16AC0EA9BB9A4B501
dist\BUILD_INFO.json 334C2AC5BB4B85F72AC4FFAFD1C5DE823FCCF2E282378A8080A99EE8C670AA46
dist\game\java.cfg 58F43F6EDDA14E3611ECECB2CEE59CD665DCC20CD8BE0F34B20964C451E17A8B
dist\login\java.cfg 0349FA61141B37F5A07D2393253BE6BFDC9D1D02ED2B736616B72ECADD7D3AD1
dist\game\config\Database.ini 348F71AB1E262A314190ECF1AB9DB535190A8276393F91F6B9D6051296C084D7
dist\login\config\Database.ini 348F71AB1E262A314190ECF1AB9DB535190A8276393F91F6B9D6051296C084D7
dist\game\config\Custom\PhantomPlayers.ini 5AE886763A3D460B8C94E20EBE3D3ECADD3A51A7079DDB57A25450F22DEE00EE
dist\game\config\Custom\PhantomGeoTrainer.ini 151E56C8F9B99A4A487901D51F48561BA578772401AC43437C75E784A29E28C4
dist\game\config\OwnerConfig.json 117952B6E7ACABD404FD54F01C48127D3B172681F609B84FDD4871E1006586E2
dist\game\config\Server.ini 8774AD0EC04CC3A6F6AF7711DF8BA826C213D7C1637DEE60766108C5CC8E8EB8
dist\game\config\Interface.ini 7FB3F118039C5CD29DDB91AB6E3C3EB18AF510006FF83B3D93604CCC896777FB
dist\game\config\GeoEngine.ini D89D14874DB16AB7E852A028FE7AB31A01A0CD1EE808349E63EDB1C763697ACB
```

Собственный `D:\Temp\Codex\PhantomWorld\PHANTOM-AUTONOMOUS-SKILL-JOURNEYS-073\r16j` очищен после проверки маркера, абсолютного пути, ссылок, процессов и эксклюзивного открытия файлов. Удалено 33 391 файл, 247 783 786 байт, около 236,3 МиБ, плюс 18 промежуточных логов, 258 386 байт. В M оставлен только свой `.phantom-local/logs/PHANTOM-AUTONOMOUS-SKILL-JOURNEYS-073/evidence073.txt` (3533 байта) для ручной сверки прогонов, вне Git. Своих процессов, подключений, резервных копий и препятствий очистке нет. Службы, Академия 072, её процессы, георазведка и Bartz не управлялись. Деплоя, второго сервера, правок конфигов и Computer Use не было.

### Git

Основание — прямое поручение владельца, AGENTS и LIVE_AND_GIT. Ниже F разворачивается в точные пути с префиксом M/, C — 12 файлов CONTEXT относительно M, включая XML. B и H определены в K0. Команды сверки и выпуска из корня, кроме явно модульных срезов.

```text
git remote get-url origin
git symbolic-ref --short HEAD
git status --short --branch
git fetch origin
git ls-remote --exit-code origin refs/heads/feature/phantom-world
git rev-parse HEAD refs/remotes/origin/feature/phantom-world
git merge-base --is-ancestor B HEAD
git merge-base --is-ancestor H HEAD
git log -3 --format="%H %P %s"
git diff --name-only H B -- C
git status --short -- java test build.xml
git status --short --branch -- F
git status --short -- <M/.phantom-local/logs/PHANTOM-AUTONOMOUS-SKILL-JOURNEYS-073>
git diff --stat -- F
git diff --check -- F
git diff -- F
git add -- F
git diff --cached --check -- F
git diff --cached --stat -- F
git diff --cached -- F
git commit --only -m "phantom(task-073): retry timed-out trainer journeys using proven walks" -- F
git push origin HEAD:refs/heads/feature/phantom-world
git ls-remote --exit-code origin refs/heads/feature/phantom-world
```

Для изоляции из M использовались `git ls-tree --name-only HEAD ./dist/` и срезы libs/, game/data/, game/data/stats/, game/data/phantoms/, также `git ls-tree -d --name-only HEAD:./dist`, `git ls-tree -d --name-only HEAD:./dist/game/data`, `git ls-tree --name-only HEAD:./dist/libs`. Вариант `git archive HEAD:./` из модуля не нашёл build.xml. Успешный экспорт из корня без файла архива — `git archive HEAD:L2J_Mobius_CT_2.6_HighFive <входы> | tar -xf - -C $shadow`, где $shadow = S. Входы экспортированы группами из B до наложения восьми проверяемых Java-файлов.

```text
build.xml java test tools/AntBuildPaths.java tools/OwnerConfig.ps1 tools/phantom-runtime/combat-training dist/libs dist/game/config dist/game/data/xsd dist/game/data/stats dist/game/data/phantoms/life dist/db_installer
dist/game/data/EnchantItemData.xml dist/game/data/EnchantItemGroups.xml dist/game/data/CategoryData.xml dist/game/data/SkillLearn.xml dist/game/data/ElementalAttributeData.xml dist/game/data/EnchantSkillGroups.xml dist/game/data/ItemAuctions.xml dist/game/data/Recipes.xml dist/game/data/phantoms/progression
dist/game/data/scripts/handlers dist/game/data/Doors.xml dist/game/data/zones dist/game/data/mapregion dist/game/data/custom dist/game/data/teleporters
dist/game/data/scripts
dist/game/data/EnchantItemOptions.xml dist/game/data/InstanceNames.xml dist/game/data/instances
dist/game/data/Routes.xml dist/game/data/FenceData.xml
dist/game/data/html/trainer
```

Первый fetch в песочнице exit 255, разрешённый повтор exit 0. Начальный status предупредил об ограничениях доступа к частным каталогам combat-training. Чужие изменения VillageMaster, ClanMember, TASK109, Studio, конфиги и знания оставлены на месте. Первая проверка diff нашла CR на изменённой строке PhantomSystem, после точечной правки exit 0. В выпуск входит один атомарный commit с родителем B. Его полный SHA для кода и отчёта, результат push и независимый ls-remote фиксируются в итоговом сообщении после публикации. Перед push повторяются fetch и сверка ветки.

- Mojibake-маркеры в изменённых файлах проверены. Полный набор, совпадений нет.
- Escaped Cyrillic в изменённых файлах проверены. Включая XML в обоих регистрах, совпадений нет.
- На подготовку отчёта прошло около 37 минут, счётчик Goal около 347 тыс. токенов. Крупные затраты — сборка, загрузка XML и сценарии на реальном движении.

### Граница приёмки

Для K5–K6 остаются **NOT_RUN** `phantom-progression-server-integration-test`, `phantom-progression-durability-test` и связанная поездка с оплатой. Нужны подлинные локальные входы TEST, проверка точного манифеста, SELECT DATABASE(), @@port, requireExactDatabaseMetadata, прав пользователя, свободного phantom_t004_<seed>, отсутствия конкурирующего прогона и принадлежности всех строк. Затем требуется связать один идентификатор намерения с CLASS, дельтой 150 → 100 SP и 0 предметов, рангом 3:1 после холодного чтения, сорванным возвратом, возобновлением без второго списания и наблюдаемым продолжением FARM. Завершить сверкой остатков своих фикстур и соединений. Допуск на Bartz отдельный. Следующий Goal не начат.
