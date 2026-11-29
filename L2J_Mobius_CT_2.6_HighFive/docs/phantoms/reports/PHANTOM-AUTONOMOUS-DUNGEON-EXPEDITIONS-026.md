# PHANTOM-AUTONOMOUS-DUNGEON-EXPEDITIONS-026

29 ноября 2026 года · feature/phantom-world

На Bartz33331 установлена поставка 026. Штатный контрольный STOP/START и короткая проверка обычного боя прошли. Нативные вход и выход для трёх семейств контента подтверждены в изолированной TEST33332. Редкие сценарии боя и получения наград отмечены отдельно.

| Требование | Результат |
| --- | --- |
| D1 | CODE_READY. Планировщик сравнивает SSQ и ordinary FARM с учётом уровня, устойчивости и маршрута. Rift и Kamaloka57 используют общий с 025 слот и двустороннее согласие. Подходящая готовая Party допускается целиком. Для Kamaloka57 возможен ограниченный подбор ближайших solo через того же владельца Party. |
| D2 | CODE_READY и частичный TEST_OBSERVED. Сохранены 17 доказанных связей 016, парные Ziggurat, владельцы Travel/FARM и проверка real landing. Для Catacomb и Necropolis подтверждены нативная посадка и правильный выход. Промежуточный WALK до спота и полный групповой цикл с наградой не наблюдались. |
| D3 | CODE_READY и частичный TEST_OBSERVED. Готовая согласившаяся Party рядом с Oracle либо в комнате ожидания получает tier по наличному составу и ресурсам. Rift списывает штатные fragments, подтверждает фактическую комнату и выдаёт точные цели Combat. Native timer, разрешённые guardian actions и выход связаны с конкретной сессией и поколением комнаты. Старый rift.prepare сохраняет readiness-only. Подход из дальних регионов и бой с наградой в комнате не наблюдались. |
| D4 | CODE_READY и частичный TEST_OBSERVED. NPC 30332, событие 0, template 57, boss 18554, уровни каталога 18–28. Выбор учитывает доступные боевые умения, лечение, HP/MP, дистанцию и reuse каждого участника. Общий мир подтверждается для всего состава перед боем. Победа требует штатного boss-death и нового reuse. Fixture прошёл допуск двух участников и штатный выход по abort. Бой обоих участников, победа и награда остались NOT_OBSERVED. |
| D5 | CODE_READY. Переиспользованы текущие владельцы Combat, Party Tactics, route, loot и Goal. Rift сверяет поколение комнаты, Kamaloka проверяет точный world и поколение цели. При отмене завершение принятых действий предшествует native exit и ordinary readmission. Прямой урон пишет подтверждённые контексты маршрутов 11–13 в v1. Полный цикл recovery с активной экспедицией и live-наградой не наблюдался. |
| D6 | LIVE_OBSERVED. JDK 25, штатная Ant-упаковка единственной поставки, точечный откат, штатный контрольный STOP/START и сохранение состояния. TEST33332 выведена из работы. |

### Доступные виды инстансов

| Семейство | Состояние |
| --- | --- |
| Kamaloka57 | CODE_READY для согласившейся управляемой Party. |
| Pailaka 128 / template 43 | Существующий явный индивидуальный маршрут QuestInstance. |
| Другие Hall / Rim Kamaloka | NOT_READY для автоэкспедиции. В допуске группы закреплены script, NPC, событие и template 57. У прочих входов нет проверенной связки. |
| Labyrinth | NOT_READY для автоэкспедиции. Нужны нативный допуск, проверка фаз и тактика конкретного шаблона. |
| Прочие шаблоны | NOT_READY для автоэкспедиции. Каталог поддержанного группового входа их не содержит. |

Таблица описывает границу допуска. Для неизвестной явной цели QuestInstance возвращает типизированный FAIL с причиной questinstance.content.unsupported. Автономный выбор такую цель не публикует.

| Gate | Факт |
| --- | --- |
| K0 | LIVE_OBSERVED. Manifest 8/8. Свежие origin и FETCH_HEAD перед второй частью совпали с ccac6e70b26e15b3d2d779322dc8349c26154871. Baseline 352d19f41a0ce49bc70005328c818c194d595014 и STOP fixes 1101eb82533, b37eae1bc9, 6b6c36cf40, 89dab5ff9e3 присутствуют в ancestry. Read-only census выполнен до STOP. |
| K1 | TEST_OBSERVED для SSQ policy 3/3, raid assembly 3/3 и Rift consent 2/2. Общий слот используется Rift, Kamaloka и 025. Прямого живого наблюдения согласия на экспедицию в коротком окне не было. |
| K2 | PARTIAL. DungeonGatekeeperAccessChecks 6/6. Catacomb 31114 → 31120 и Necropolis 31095 → 31103 прошли admission, actual landing и paired exit. Fixture ставил актёра рядом с внутренним Ziggurat для проверки выхода. Между этими событиями физический маршрут, Party FARM и лут не наблюдались. |
| K3 | PARTIAL. Нативные preflight, сбор fee с двух участников, фактическая высадка, штатный спавн, timer callback, отказ для старого room generation, закрытие точной сессии и выход в waiting room прошли. Fixture вызвал штатный callback без ожидания полного таймера. Каст, kill, reward, manual jump и полный выход из waiting room не были доказаны отдельно. |
| K4 | PARTIAL. Kamaloka57 Party2 и точный world подтверждены. Отказ не-лидеру, устаревшему составу и повторному запросу проверен. Штатное завершение abort вывело обоих, Party сохранилась, reuse не выдан. Db-free reuse/admission 5/5. Exact boss kill, совместный бой и human mixed party end-to-end остались NOT_OBSERVED. |
| K5 | PARTIAL. Party route 9/9, Party tactics 22/22, Combat ownership 38/38, Shutdown103 3/3. Проверены ограждение старого поколения комнаты и выход с abort без ложной победы. Формат v1, все прежние ключи и dedup receipts сохранены. Адресный STOP при живой экспедиции и фактическая передача её участников обратно в ordinary остаются NOT_OBSERVED. |
| K6 | TEST_OBSERVED. JDK 25 скомпилировал 2463 production и 578 test inputs, exit 0. OwnerProfileVerifier 38/38 read-only. Итоговый Ant jar в scratch, exit 0. Нативная TEST33332, exit 0. Для трёх старых Rift suites ранее воспроизведены четыре одинаковых падения на исходном 025 и 026, связанные с прежним NEEDS_ROLE. Полный ant verify и DB-backed Goal036 не запускались. |
| K7 | LIVE_OBSERVED для установки, обычной игры, STOP/START и сохранения масштаба. Естественные SSQ, Rift и Kamaloka57 не наблюдались. В успешном финальном census уровни ordinary 2–9. |

### Поставка и Bartz

- Код установленного JAR 2eab1fdb5a5c5fcbcd7e8a81f0113f5e3855d34c. SHA-256 GameServer.jar F7ED7607B4E9832FB25DE65C0502515DF592927B3EBE847E045F7435681B3134. SHA-256 BUILD_INFO.json DCB4B6387F5B07C4CB259D2FD679E01E5AFDB3B773E1C309A0257ED4BE410110. LF-нормализованный SHA-256 скрипта Kamaloka c1ebab288f23af903b67f5a66824be208e2f0a8a1b0a12ccdf695cb571ed2e2b совпал с каталогом.
- Старый GS 4376 остановлен штатным RequestShutdown. Новый GS 31404 зарегистрировался как Bartz. При контрольном STOP запрос и выход вернули 0. После первого неполного drain финальный завершился штатно. Слушатель 7777 исчез, SQL подтвердил 0 ordinary/scout online=2 и 0 pending owned STORE. Суммарный сохранённый EXP/SP ordinary вырос с 9351338/720003 после первого STOP до 9381669/722163 после контрольного. Эти агрегаты не атрибутируют весь прирост одному бою.
- Финальный GS 30116 слушает 7777, LS 10736 сохранил 2106/9014, MariaDB 18764 обслуживает только проверенный маршрут Bartz33331 для этой задачи. Схема l2jmobiush5_phantom_test_131, datadir в .phantom-local/logs/TASK131/sql-lanes/owner-play-002/sql-task131/data. Окна Mobius GS/LS подтверждены по дескрипторам интерактивной сессии. После последнего START журнал дал три обычные атаки и один каст. Выборка перед контрольным STOP показала 0,18–1,50 мс тактического расчёта обычного боя.
- Успешный финальный census подтвердил 5000 READY, 128 ordinary, 32/32 scouts ALWAYS, cap 160, heap 12288 MiB, 200 лавок, quarantine 24 и ноль pending owned STORE. Профиль 7 сохранил 141343 EXP и 6875 SP. Saved HP=0 у 7 online и 1207 offline в этом срезе. Следующий срез застал 127 ordinary и один моментальный STORE во время штатной работы.
- Java-классы собраны с точными tracked blobs для VillageMaster.java и ClanMember.java. SHA обоих пользовательских WIP, LoginServer.jar, активных конфигов population, TRAIN, QoL, rates и JDBC совпали до и после. MAIN3308, SQL-данные Bartz и настройки игры исключены из операций записи. Изначальные предупреждения JDBC-default и XSD ipconfig в fixture не повлияли на exit 0.
- Точка отката D:\Backups\PhantomWorld\PHANTOM-AUTONOMOUS-DUNGEON-EXPEDITIONS-026\r20261129-final, 13 250 738 байт. В ней прежние JAR, BUILD_INFO, совместимая пара Kamaloka и SHA256SUMS/RESTORE.md. Проверены SHA и линковка прежнего скрипта со старым JAR. Откат не потребовался.

### Сохранённые знания

Срез 18:28:35 EET после контрольного STOP и в ходе последнего START получен двумя одинаковыми чтениями без дополнительного STOP. Из 168 проверенных файлов 156 меняются относительно предыдущей публикации. GeoData содержит 203 региона .l2j, fingerprint 46b8d2d574d0b6c48dcd84a5163c2953d227f9f36207bf769cbf26ead0b6a80c.

В 162 регионах сохранено 483185 PROVEN, прирост 11645 относительно 352d19f4 и 4633 относительно ccac6e70. Успешных прибытий 715732, прирост 20619 и 7976 соответственно. Journeys 25333/7599, из завершённых 7 межрегиональных. Все ранее опубликованные PROVEN, счётчики прибытия и journey keys проверены по ключам. Потерь PROVEN не найдено.

Experience v1 revision 685, прирост 22 к 352d19f4 и 2 к ccac6e70. Shared 186, personal 514, profiles 113, contexts 117, receipts 685, experiments 0. Прежние ключи и receipts сохранены. CRC32C b1f483d4, SHA-256 c3a3f7b9d8dbc4c43db43ac11e7277f28dc6dccbdfd80555f823f9b8345b2dfa. Last-good отдельно прошёл проверку, revision 683, CRC32C f50eee0c. Он остаётся на диске Bartz.

### Проверки и рабочие файлы

- Read-first включил восемь файлов пакета, правила репозитория, историю 016 и 023–025, текущих владельцев SSQ/Rift/Kamaloka, Party, Combat, Goal, Navigation и STOP. Вторая часть кода ограничена 14 путями. Исключение из обычного лимита охватывает связанные Java, script, catalogue и два теста. Единственный нативный fixture использовал TEST33332, где потребовалась точная изоляция схемы и штатный таймер освобождения Kamaloka.
- Mojibake-маркеры в изменённых файлах проверены.
- Escaped Cyrillic в изменённых файлах проверена.
- Scratch D:\Temp\Codex\PhantomWorld\PHANTOM-AUTONOMOUS-DUNGEON-EXPEDITIONS-026\goal026-r02 занимал около 266 МБ перед уборкой. TEST MariaDB PID 37820 штатно вышел с кодом 0, порт 33332 освободился. Краткие квитанции приёмки помещены в .phantom-local/logs/PHANTOM-AUTONOMOUS-DUNGEON-EXPEDITIONS-026/release-r02.
- Git использован для fresh fetch/readback, branch/status/ancestry, чтения точных blobs, exact allowlist, scoped commit и обычного push. Порядок публикации — код и отчёт, затем отдельный коммит только travel learned и experience-v1.bin.

027 не начат.
