# PHANTOM-HISTORICAL-PROGRESSION-AND-RECOVERY-028

30 ноября 2026, Bartz, ветка `feature/phantom-world`.

**PARTIAL.** Штатная поставка 028 работает на Bartz. Адресные механизмы воспроизведены и проверены в TEST33332. Причины пауз исходных live профилей и полный цикл восстановления ресурсов в фоне остаются открытыми.

## D1–D4. Причины и исправления

- D1. Манифест 8/8 по размеру и SHA-256. Исходные HEAD и свежий origin совпали с `c7050e08b57eac874b6dbb3110ce839ffa0d7845`. Установленный 027-r02 имел source `ef5f131019dcc993d27e9a467c9e52a497684f3a` и SHA-256 `C02528ADB79E84EFFD5DC7142D30606DE4AF44590D9560955951B00AD88129D7`. 027-r02 и проверенный STOP-предшественник входят в ancestry.
- D1. Начальный read-only срез Bartz33331 показал 5000 READY, 128 online ordinary, 1253 offline HP0, 0 online HP0 и 0 pending owned STORE. У четырёх адресных DEAD-заявок 43, 96, 3595 и 4637 курсор совпал с утренним. У других выбранных заявок были изменения. Доступный observer по этим профилям отсутствовал. Причина паузы конкретной live-заявки и распределение задержек очереди остаются неизвестны.
- D2. До исправления FAILED-заявка со сроком следующей пробы продолжала перечитывать history. На 32 тактах было 37 чтений при исходных 5. Регрессия теперь подтверждает 0 чтений до срока и завершение той же заявки после снятия причины. Используется существующая delayed queue. Mixed backlog сохранил выделенный ход обычной истории, текущего календаря и native release.
- D2–D3. Один допустимый clock-only DEAD write раньше потреблял рабочий бюджет по числу минут. На TEST33332 при бюджете в одну операцию из восьми доступных минут проходила одна. Теперь writer закрывает все восемь одним ходом, сохраняет request/ordinal и отдаёт оставшийся рабочий бюджет другим заявкам. Предел размера диапазона, exact claim, native intent, Party и STORE-фенсы сохранены.
- D3. После фиксации DEAD-диапазона штатный native Town Return сохранил READY и положительный HP при прежней квитанции catchup. Пустой диапазон сохранил EXP/SP, витальные показатели, инвентарь и состояние DEAD до вызова recovery. Исправление ускоряет закрытие уже разрешённого окна. Полный initial debt по всем историческим DEAD-профилям не измерен.
- D4. Детерминированная модель воспроизвела одинаковый нулевой результат для исчерпанного ресурса и недостаточного бюджета времени. История теперь передаёт эти исходы штатному replan в canonical idle с переоценкой цели и возможностью native rest при допуске. Смена плана требует текущих claim/Goal/снимка владельца. Виртуальный отдых и выдача ресурсов в этом изменении отсутствуют.

## D5. Доказательства на TEST33332

- В целевой проверке 028, 028d, 028s прошли 3/3 с seed `33003312` и test profile ID base 13. TEST — отдельные PID/datadir, loopback 33332, штатная тестовая схема и 127 tracked SQL-скриптов. В scratch у двух test-only исходников общая привязка 3308 была заменена на точную 33332. Рабочий guard, SQL-схемы и конфигурация Bartz в эту правку не входили. TEST остановлена штатным admin shutdown.
- Solo ordinary. Два точных `HISTORICAL_FARM` сохранили EXP 1167→1377, +20 SP и +110 Adena. Первый award пересёк stock threshold 3→4 и пометил scalar для native refresh. После перезапуска runtime fixture и обновления native context прошёл второй award. На границе виртуального SQL writer персонажа не было в World. Повтор принятой операции вернул IDEMPOTENT, таблица characters совпала с durable state.
- Spoil. В финальном fixture learned 42/254 rank 1 дали spoil-only item 41 ×8 у stock NPC 20539, с точной сверкой item row. При отдельном запуске наблюдался item 1872 ×20 у stock NPC 20533. Контроль без learned evidence не получил spoil entitlement. NPC шаблона на штатной точке остался в World с тем же HP. Отдельная durable проверка дополнительных предметов из обычного death drop остаётся открытой.
- Дополнительный native recovery-teleport suite прошёл 8/8. Целевые DB-free ecology-наборы прошли 1+6+5+3. Модель наград, расходов, RNG и обычного spoil прошла 10/10. Пройдены canonical idle range, DEAD_IDLE_027 и STOP023_549 с отрицательными контролями старого epoch и неполного STORE.
- В запуске предшествующих сценариев 033A прошли 02 и 20. Сценарий 03 остановился на `catchup.native_context.state_conflict`: fixture пишет новый background row без перепривязки PNC, до целевого fault point. Сценарий 18 пытается привязать второй historical service к тому же владельцу. Эти результаты не засчитаны как replay и idle passes. Отдельные адресные сценарии 028 проверяют фактические операции без этих подмен.
- Общий `ant verify` не запускался из-за DB-маршрутов, привязанных к 3308, и несвязанных сценариев. На MAIN3308 запросы не выполнялись.

## D6. Поставка

- JDK25 / Ant `compile-tests` и `jar` в shadow. Owner profile 38/38. Финальный source `2c63c7c10afd59827771114667ddb1eedf7bba8c`, 2463 Java inputs, SHA-256 инвентаря `F0AE71380D8FC89633A85F30AD1E1F8B4EF0F8EA17D3CAD2AEDC7A35FC6E2F7F`. Финальный GameServer.jar `E8A3434159A04275CEECC77344A67ABF4B4427009187E85E2BB679BF912E2908`.
- Старый GS 23516 завершил штатный STOP. Начальный `deadline:population_ecology` сменился финальным `stopped=true` за 6110 мс. Общий shutdown 37 секунд. После выхода GS порт 7777 был свободен, в согласованном снимке 5000 READY, 0 online ordinary и 0 pending STORE. Защищённый профиль 7 остался INCONSISTENT, EXP 141343, SP 6875.
- Rollback в `D:\Backups\PhantomWorld\PHANTOM-HISTORICAL-PROGRESSION-AND-RECOVERY-028\g028`, пара JAR и BUILD_INFO, SHA256SUMS и RESTORE.txt. Откат бинарной поставки не требует отката SQL или learned.
- Штатный `dist/START.cmd` поднял GS 28468, `javaw.exe`, Session 1, heap 12 288 МиБ. Сохранились LS 10736 на 2106/9014 и MariaDB Bartz 18764 на 33331. Совпали SHA-256 всех 11 защищённых файлов. Config cap 160, dedicated count 32, schedule ALWAYS.
- Срезы 13:24:59 и 13:26:24 EET подтвердили 5000 READY, 48→112 ordinary online, 32/32 скаута, 200 лавок, quarantine 24 и 0 pending STORE. В 13:26:24 initial debt сохранялся у 1493 живых и 709 DEAD. p50/p95 в виртуальных минутах 8420/22071 и 8233/20586 соответственно. Это расстояние до initial target, возраст заявки из этих чисел не выводится.
- Из 16 адресных профилей 15 сохранили offline, identity и lastAccess. У них EXP/SP и сохранённые курсоры совпали с исходным срезом. У 89 cursor продвинулся на 45 минут с изменением lastAccess. Exact live virtual reward в этом коротком наблюдении не атрибутирован. Естественный рост агрегированных EXP/SP не используется как подтверждение офлайн-наград.
- Итоговый срез 13:28:35 EET одновременно подтвердил 5000 READY, 128 ordinary online, 32/32 скаута, 200 лавок, quarantine 24 и 0 pending STORE. Online HP0 в этом срезе 0. Bartz оставлен работающим на проверенном JAR.

## Снимок знаний и scope

- `4f289dc71a2dae5d9d4fc531d3ac3e893a0c8c28` содержит только знания. Два одинаковых чтения 167 файлов, 44 972 341 байт. Изменены 159 путей, после staging и commit сверены байты всех 167. Checkpoint `.previous` остался локальным.
- Travel PROVEN 506498→561681, arrivals 760667→879742, journeys attempts/completed/interregional 27946/8114/7→38185/8961/7. Все опубликованные PROVEN-ключи и arrival counters сохранены. 15899 вытеснений затронули записи без подтверждённых прибытий в полных шардах. Physical witness остаётся ограниченным журналом. Geo fingerprint `46b8d2d574d0b6c48dcd84a5163c2953d227f9f36207bf769cbf26ead0b6a80c`.
- Combat format 1, revision 984→1135, shared 199→208, personal 678→775, receipts 984→1135. Все прежние ключи, квитанции и порядок отметок обновления сохранены. CRC32C `1798dcd9`, SHA-256 `1444f3c9e7d58ad079e83f3a8d02b59dda53123505b7bb4db4fb7a67daee8d23`.
- Production scope: `PhantomPopulationEcologyService.java`, `PhantomHistoricalBackgroundService.java`, `PhantomBackgroundService.java`. Focused suites: `PhantomPopulationEcologyGoal033Suite.java`, `PhantomLivingWorld112Checks.java`, `PhantomHistoricalBackgroundGoal033ASuite.java`. Временные тестовые артефакты и live-конфиги в Git не включены.
- Read-set: пакет 028, module AGENTS, workflow, current status, release contract, отчёт 027-r02 и указанные ecology/history/transaction/authority пути. Дополнительно прочитаны focused runtime suites, TEST guard и код форматов learned для побайтовой проверки.
- Scoped source commits `6d29e322c2e3065bf61c80487055c48d2c845807` и `104e0849f4f4cb7ec71b693a55f99ae437c10da2`. В `2c63c7c10afd59827771114667ddb1eedf7bba8c` восстановлен исходный LF тестового файла. Итоговый diff шести Java-файлов 368+/25−.
- Git использован по разрешению задачи. Для привязки `git symbolic-ref --short HEAD`, `git rev-parse HEAD`, `git ls-remote --exit-code origin refs/heads/feature/phantom-world`, `git merge-base --is-ancestor <baseline> HEAD`, `git status --short -uno -- <exact paths>`. Для входов и scope `git archive --format=zip --output=<scratch zip> <ref> -- <exact paths>`, `git ls-tree -r HEAD -- <exact paths>`, `git -c core.whitespace=cr-at-eol diff --check <baseline> HEAD --`, `git diff-tree --no-commit-id --name-only -r HEAD`. Для записи `git add -- <exact paths>` и `git commit --only -m <message> -- <exact paths>`. Снимок знаний staged из изолированного `--work-tree`, сверены `git hash-object --no-filters --stdin-paths` и `git ls-files --stage -- <exact paths>`. Публикация обычным `git push origin HEAD:refs/heads/feature/phantom-world` с отдельным `git ls-remote --exit-code origin refs/heads/feature/phantom-world`.
- Scratch `D:\Temp\Codex\PhantomWorld\PHANTOM-HISTORICAL-PROGRESSION-AND-RECOVERY-028\g028` удалён после чистой остановки TEST33332 и проверок ownership, reparse и writers. Удалено 546 283 842 байта. В `.phantom-local/logs/PHANTOM-HISTORICAL-PROGRESSION-AND-RECOVERY-028/g028` оставлены 10 315 байт: срезы, факт тестов, проверка знаний и квитанция уборки. Rollback сохранён отдельно. Активны только подтверждённые процессы Bartz в scope задачи. Cleanup-блокеров нет.

## K0–K7

| Gate | Результат |
| --- | --- |
| K0 | Проверены baseline, manifest, ancestry и identity Bartz. |
| K1 | PARTIAL. RED→GREEN трёх воспроизведённых механизмов. Причина пауз в отдельных старых live заявках не установлена без operator transport. |
| K2 | Проверены delayed retry, дедупликация работы и освобождение рабочего бюджета DEAD; mixed scheduler/STOP focused PASS. |
| K3 | TEST33332 PASS для exact DEAD history → native Town Return → durable READY. Продвижение старых live DEAD заявок требует наблюдения. |
| K4 | PARTIAL. TEST33332 PASS для повторного ordinary EXP/SP/Adena и stock spoil с negative entitlement и неизменным World NPC. Durable ordinary non-Adena loot отдельно не доказан. |
| K5 | PARTIAL. TEST33332 PASS для level-up → restart fixture → native refresh → второй virtual award и idempotent replay. Истощение проверено моделью и классификацией replan. Длительное восстановление ресурсов в живом цикле не наблюдалось. |
| K6 | Штатный STOP/START и итоговая вместимость подтверждены. Exact live virtual award не наблюдался. |
| K7 | Снимок знаний проверен. Сохранены отдельный knowledge-only commit и rollback. |

- Mojibake-маркеры в изменённых файлах проверены. Совпадений нет.
- Escaped Cyrillic в изменённых файлах проверен отдельно. Совпадений нет.
