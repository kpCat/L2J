# PHANTOM-VIRTUAL-REST-AND-FARM-035

**SUCCESS.** D1–D6 и K0–K7 завершены 3 декабря 2026, EET. Ветка `feature/phantom-world`. Код `cc1e9d3065ae139f6d20b51720f4b14f78c4b03c`. Финальный GameServer.jar имеет SHA-256 `B85625E8189DA9FEE1ED1D5B3082C944E3A783BDDB86D887BBA710383F928A13`.

## D1 и K0. Воспроизведение на 034

Все восемь файлов пакета совпали с манифестом. Свежие fetch и readback подтвердили базу `5a966bfa088cdb0fe9b2ca2c0c6871b2020ed345` и ancestry. Установленный код 034 был `86eaf585353db86ba4fca81e8d369cf55958d9b9`, SHA-256 JAR `9AB9E8D1E758527183A1EC05FEB4A560AF9CA757C45E3A65C98E214539EFF09C`.

В read-only census Bartz на 22:10:46 было 5000 READY и 24 INCONSISTENT. Из 4872 offline READY у 2209 история находилась в RUNNING. Суммарный EXP offline READY в этом срезе составил 14 729 775. В журнале JVM 034 на 22:00:46 было 331 исторических FARM-пакетов и 66 остановок RESOURCE_RESERVE. В 034 под этой причиной могли скрываться нехватка HP/MP, невозможный cast или отсутствие обязательного ресурса.

На точном JAR 034 тест с уровнем 3, штатным Human Mystic, seed `33003312` и занятым физическим слотом сохранил HP 1, MP 0, EXP 363 и SP 0 за все восемь виртуальных минут. Курсор двигался по `HISTORICAL_IDLE`. RED завершился кодом 1 на требовании восстановить HP/MP. На 034 выбранный каст исчезал из snapshot при MP 0, хотя ранг 1177/1 был выучен.

## D2. Оплаченная виртуальная минута

`HISTORICAL_REST` использует существующие historical claim, транзакцию Background, PNC и квитанцию. Нативный capture подтверждает стоячие значения `Formulas.calcHpRegen` и `calcMpRegen`, период `Formulas.getRegeneratePeriod` и эффективные пределы `getMaxRecoverableHp/Mp`. Одна минута оплачивает 20 штатных тиков по 3 секунды. При записи в целочисленные канонические HP/MP результат округляется вниз.

Дополнительное подтверждение регена хранится рядом с PNC. Его привязка учитывает ревизию PNC, дайджест состояния и текущие коэффициенты регена. Форматы исходного PNC, Background state и курсора остаются совместимыми с 034. Для профилей, у которых подтверждение ещё отсутствует, действует существующий нативный путь. Обычный текущий FARM остаётся на прежнем владельце времени. Виртуальный REST применяется в историческом catchup.

## D3 и K1–K2. Возврат к FARM и Spoil/Sweep

Для FARM проверяются штатная цель, реальная стоимость и возможность встречи после восстановления. Нехватка обязательного предмета и MP-стоимость выше достижимого максимума получают отдельные причины отказа. При уже оплаченном поиске, бое или движении продолжается существующая квитанция. Canonical idle с низкими HP перепроверяет FARM сразу после REST, а годная FARM-цель удерживается при устранимом дефиците.

В TEST33332 при cap 1 штатный кастер со skill 1177/1 и стоимостью 9 MP за каст за первую минуту перешёл с HP 1 и MP 0 на HP 42 и MP 32. Во вторую минуту исходного исторического запроса он получил 105 EXP и 10 SP по обычной FARM-квитанции. Первые восемь минут дали +630 EXP и +60 SP против нулевых дельт на 034 с тем же исходным персонажем и seed. За 12 минут на окончательном JAR получено +1050 EXP и +100 SP. Повторный REST и последующая выплата прошли под тем же запросом. В World, online, lastAccess и epoch держателя слота изменений от виртуальных действий не было. Проверены штатная скорость, частичное восстановление, уменьшенный предел, значения выше предела и нулевые рейты.

Отдельный Dwarven Fighter сначала восстановил HP, затем под тем же запросом получил +315 EXP и предмет 41 через Spoil/Sweep 42/254 от NPC 20539. Проверены канонические строки предметов и прогрессии.

## D4 и K3–K4. Владение, откат и повтор

REST блокируется для DEAD, оплаченного хвоста боя или travel, текущего champion, неподтверждённой позиции или PNC и конкурирующих нативных обязательств. Авторитет позиции, владелец, видимость и каноническое offline-состояние перепроверяются перед commit. Строки EXP/SP, CP, координат, снаряжения и навыков не входят в SQL UPDATE REST. Транзакция проверяет точное рассчитанное восстановление и сохраняет HP/MP, PNC, квитанцию и следующий курсор вместе.

TEST откатил запись после подготовки курсора как при искусственном сбое, так и при появлении наблюдателя перед commit. HP/MP, PNC и курсор остались прежними. При потере ответа после commit был подтверждён выполненный результат. Повтор той же квитанции вернул идемпотентный результат без повторного восстановления и без второго события в счётчиках. Отдельные регрессии 029, 033 и 034 закрывают продолжение champion, ограничение приватного допуска, старую и отсутствующую PNC, а также удержанный STORE. При отсутствии допуска текущий claim освобождает операцию Background, сохраняя сохранённые XYZ и vitals для штатной передачи.

## D5 и K5. Проверки окончательного JAR

JDK 25 и Ant. `ant -f build.xml jar compile-tests` на побайтных Git-входах завершился кодом 0. Скомпилировано 2465 production-файлов и 579 TEST-файлов. Owner profile 38/38. Манифест 2474 входов Java, build.xml и библиотек имеет SHA-256 `7FB07CDD0B2C824CE32B1699EB83BB815121E863FB67DF2ED0CF0780EFB3F4F6`.

| Runner и фильтры | Результат |
|---|---|
| `historical-background-goal033a 33003312`, `035,035s` | 2/2, exit 0 |
| Тот же runner, по отдельности `028d`, `029`, `032`, `033`, `033s`, `033cap` | Каждый 1/1, exit 0 |
| Тот же runner, `034h,034u,034a` | 3/3, exit 0 |
| `background-model 15001501` | 14/14, exit 0 |
| `activity-scheduler 20260725001` | 40/40, exit 0 |
| `pwsh -NoProfile -File tools/phantom-runtime/Test-BartzNightObserver.ps1` | PASS, exit 0 |

При первой проверке общий HP-порог задержал безопасный FARM 033/034. Он удалён из проверки активного FARM. Для scheduler понадобилась отслеживаемая TSV-fixture, извлечённая из baseline. Ранний тестовый compile отказал на явном преобразовании MP в целое, тест исправлен и пересобран. Окончательные прогоны выполнены последовательно на отдельной TEST33332 с тем же JAR. Реестр TEST после fixture пуст. Собственный SQL PID 5864 завершён через `mariadb-admin shutdown`, порт 33332 освобождён.

## D6 и K6. Поставка и короткий live smoke

Штатный `STOPGS.cmd` завершил GS 11888 с exit 0, STORE, сбросом знаний и свободным 7777. Установлены GameServer.jar и BUILD_INFO.json с SHA-256 `DB254B0552547CA74587FF79D5EF2D938DF694D37A1BD7525CD8F22C31D6520A`. Один `STARTGS.cmd` и штатный `STATUS.cmd` подтвердили GS 25000, UTC ticks 639319276897643605, установленный исходный commit и регистрацию Bartz. LS 20212 с ticks 639318939957280470 и MariaDB Bartz33331 20424 с ticks 639318939785010916 сохранили PID и время запуска. Совпали SHA-256 11 защищённых файлов поставки. SQL-операции задачи на живой базе были read-only и ограничены Bartz33331.

В 22:53:03 занято 160/160 физических мест. Из них 128 ordinary и 32 активных и материализованных dedicated scouts в режиме ALWAYS. В соседних срезах число scouts колебалось от 30 до 32. Журнал запуска подтвердил 203 Geo-региона, 200 offline traders и heap 12 ГиБ. В 22:55:04 read-only census подтвердил 5000 READY, 24 INCONSISTENT и 200 durable shop owners. Legacy TRAIN выключен. У профиля 7 совпали online 0, lastAccess, level 13, EXP 141343, SP 6875, HP 272 и MP 280. Ревизия `background.state` 9441 и raw SHA-256 `00bd631a0a523c9bc4bd835444ac94e4b3adf826e5d39bb0dc3f9a1c5d6dfbbb` совпали с 034.

Между срезами 22:50:03 и 22:55:04 из 4872 профилей, offline в обоих срезах, 25 получили +63 625 EXP и +4455 SP. У 25 выросла ревизия последней FARM-квитанции, у 69 вырос HP, у 39 продвинулся курсор того же запроса. Независимые накопительные счётчики JVM 035 в 22:55:04 зафиксировали 89 оплаченных REST-минут, +4664 HP, +1714 MP и 20 первых FARM-минут, связанных с REST того же запроса. Это наблюдение короткого окна, а не оценка ночной производительности. От старта до 22:55 зафиксировано 0 SEVERE.

Точка отката `D:/Backups/PhantomWorld/PHANTOM-VIRTUAL-REST-AND-FARM-035/g035` занимает около 12,7 МиБ. Она содержит фактические GameServer.jar и BUILD_INFO.json 034, SHA256SUMS.txt и RESTORE.md. Для обратной установки владелец отдельно выполняет штатный STOPGS, сверяет hashes, возвращает два файла, затем выполняет STARTGS и STATUS. Точка не включает SQL и learned.

### Ночной наблюдатель 031

Запущен один процесс PID 21260, созданный в 22:49:59.824 EET, UTC ticks 639319277998236843. Каталог `D:/Temp/Codex/PhantomWorld/Bartz-NightObserver/night-20261203-035`. Наблюдатель работает до 07:00 EET 4 декабря 2026. В 23:00:07 и 23:01:17 подтверждены два валидных цикла на том же GS 25000, LS 20212 и SQL 20424. Первый startup-срез в 22:50 содержал SQL и scouts, capacity появился позже. Ночных итогов на момент приёмки ещё нет.

Чтение статуса через `pwsh -NoProfile -File <HighFive>/tools/phantom-runtime/BartzNightObserver.ps1 -Action Status -RunRoot <каталог>`. Для штатного досрочного завершения существует `-Action Stop` с тем же путём. После приёмки Bartz и наблюдатель оставлены работающими. Scope соединений 035 ограничен портами Bartz и TEST33332. MAIN3308, Computer Use и 036 в выполнении задачи не использовались.

## K7. Снимок learned

После успешного STORE 034 и до старта 035 два чтения 167 файлов дали одинаковые SHA-256. SHA-256 списка `6C1F6DE63E316B1BA8E2AF512D7BFC01E2C1D046C2A4F323C15D83C804057D9B`. Fingerprint `46b8d2d574d0b6c48dcd84a5163c2953d227f9f36207bf769cbf26ead0b6a80c`. Все прежние PROVEN и подтверждённые прибытия сохранены. 131 вытеснение относится к неподтверждённым рёбрам в заполненных шардах.

PROVEN 611 540 → 611 953, arrivals 1 221 437 → 1 233 576, completed journeys 17 546 → 17 695. В combat сохранены прежние ключи и квитанции. Revision и receipts 2063 → 2139, shared 284 → 294, personal 1466 → 1510, profiles 342 → 352, experiments 0. CRC32C `457c20bc`, SHA-256 `DDA1A1D033FD8F9EE277612D827B0AF735554AF827BDFF3867648F0FC6375B4E`. Повторный подсчёт проверил каждый raw blob в индексе. В отдельном коммите `0a0415bdbbb4696afbcc9e009e57bf6fcd3d0184` изменилось 153 файла, дерево `bbfe8085bf900f2cee310aa8eb96dd9aea594df1`. Снимок сделан с 034, до первого запуска нового моделирования. Текущие learned-файлы Bartz остаются собственностью работающего JVM.

## Изменённые файлы

- В пакете Java `phantoms/background` изменены `PhantomBackgroundRest.java`, `PhantomBackgroundAuthority.java`, `L2jPhantomBackgroundAuthority.java`, `PhantomBackgroundOperationKey.java`, `PhantomBackgroundService.java`, `PhantomBackgroundSimulationPolicy.java`, `PhantomBackgroundTransaction.java`, `PhantomHistoricalBackgroundService.java` и `PhantomNativeContext.java`.
- Тесты `PhantomBackgroundRestChecks.java` и `PhantomHistoricalBackgroundGoal033ASuite.java` подтверждают stock REST, FARM, spoil и сохранение владения.
- `BartzNightObserver.ps1` и `Test-BartzNightObserver.ps1` добавляют чтение REST-счётчиков к штатной схеме наблюдения.
- Отчёт и отдельный learned-only коммит составляют остальные разрешённые артефакты. Изменения владельца сохранены вне scope коммитов 035.

## Git и проверка области изменений

Выполнены разрешённые пакетом `git symbolic-ref --short HEAD`, `git rev-parse --show-toplevel HEAD origin/feature/phantom-world`, `git worktree list`, `git remote get-url origin`, `git status --short --branch --untracked-files=normal`, адресные `git status`, `git fetch --no-tags origin refs/heads/feature/phantom-world`, `git merge-base --is-ancestor <baseline> origin/feature/phantom-world` и `git ls-remote origin refs/heads/feature/phantom-world`. Первые сетевые отказы были временными. Дополнительные read-only проверки использовали `git -c http.version=HTTP/1.1 ls-remote origin refs/heads/feature/phantom-world` и URL из манифеста. Обычный push с настроенным origin прошёл.

Для побайтного shadow, контрольных learned и точной fixture использовался адресный `git archive --format=tar --output=<scratch> <commit> -- <пути>`, для окончательных Java-входов с `-c core.autocrlf=false -c core.eol=lf`. Сверка использовала `git check-attr`, `git ls-tree`, `git ls-files --eol`, `git hash-object --no-filters`, `git hash-object --path=<путь>` и точные `git rev-parse <commit>:<путь>`. Scope проверен адресными `git diff --stat`, `git diff --numstat`, `git diff --name-only <baseline> HEAD` и `git -c core.whitespace=cr-at-eol diff --check -- <пути>`, в том числе для индекса с `--cached`.

Код и тесты добавлены `git add -- <13 точных путей>` и зафиксированы через `git commit --only -m <subject> -- <те же пути>`. Снимок добавлен через `git -c core.autocrlf=false --work-tree=<снимок> add --pathspec-from-file=<allowlist>`. Перед learned-only commit прошли `git hash-object --no-filters --stdin-paths`, `git ls-files --stage -- <пути>` и `git write-tree`; после него сверены `git rev-parse HEAD^{tree}` и `git rev-parse HEAD^`. Опубликованы ровно 13 файлов кода и тестов и 153 изменившихся learned-файла. `git push origin HEAD:refs/heads/feature/phantom-world` и последующий `git ls-remote origin refs/heads/feature/phantom-world` подтвердили remote `0a0415bdbbb4696afbcc9e009e57bf6fcd3d0184`. Для отчёта используется отдельный точечный commit на той же ветке.

## Очистка и оставленные материалы

Проверены маркер владения, канонический путь, отсутствие reparse points, процессов TEST и открытых файлов. Удалён точный run `D:/Temp/Codex/PhantomWorld/PHANTOM-VIRTUAL-REST-AND-FARM-035/g035`, включая 39 104 файла, 584 859 182 байта, около 557,8 МиБ. Блокеров очистки нет. Оставлены отчёт, точка возврата 034 и рабочий каталог активного наблюдателя, необходимый для ночных данных. Результаты предыдущего ночного запуска сохранены в его исходном каталоге.

- Mojibake-маркеры в изменённых текстовых файлах проверены отдельно.
- Escaped Cyrillic и XML escaped Cyrillic в изменённых текстовых файлах проверены отдельно.
