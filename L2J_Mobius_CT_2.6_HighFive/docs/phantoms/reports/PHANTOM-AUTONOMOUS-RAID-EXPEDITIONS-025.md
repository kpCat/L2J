# PHANTOM-AUTONOMOUS-RAID-EXPEDITIONS-025

29 ноября 2026 года · `feature/phantom-world` · **PARTIAL**

Свежий origin перед работой вернул `4386d1d489a691880213499997a8ca51a01053c8`. HEAD и remote-tracking ref совпали. Проверены manifest 8/8 по длине и SHA-256, ancestry baseline и STOP-фиксов `1101eb82533`, `b37eae1bc9`, `6b6c36cf409`, `89dab5ff9e3`.

## Границы реализации

| Часть | Результат |
| --- | --- |
| D1 | Из загруженных NPC и штатных spawn definitions строится каталог обычных world RAID с уровнем, условным потолком curse и оценкой состава. Выбор требует локального наблюдения доступной цели или entry NPC. Живой boss manager остаётся authority preflight. Сохранены профили Queen Ant 29001 и Zaken83 29181, вход 32713 и шаблон 135. |
| D2 | Одно мягкое предложение, независимый turn каждого ordinary, отказ и срок. Передача использует штатный Goal publication и точные root/epoch. После согласия и штатного yield всех допущенных бойцов стартует прежний `raid.prepare`. Обслуживается готовая полностью managed Party или существующий CC, поиск допускает ещё одну standalone Party, до 18 участников. Автономное формирование ранней Party из Solo остаётся открытым. |
| D3 | Действующий Assembly/Recruitment использует штатный invite, сверяет допустимый состав и получает подтверждение прибытия существующим route owner. Вход требует полного согласившегося состава. Нативные условия, curse и скрипт Zaken остаются authority. Полный автономный вход controlled fixture в этой поставке не наблюдался. |
| D4 | `processRaid` использует тактик 023/024, точные raid cast/attack и совместимый fallback на готовый навык. Сохранены защиты, aggro и поддержка в границах штатного Party. Рейдовый owner учитывает подтверждённую агрессию, миньонов и фактические PvP-угрозы. Межпартийная поддержка по всем допустимым целям и полное динамическое перераспределение ролей остаются частичными. |
| D5 | Таймаут сохраняет принятое право сборщика, чужая смерть не даёт победу. Смерть подтверждается для точного поколения цели и законного состава. Рейдовый опыт прямого урона использует точные квитанции и отдельный контекст v1, без экспериментов. Отход подтверждается положением. Закрытие освобождает точные рейдовые claims и публикует новый ordinary idle для штатного подбора активности. Полный переход idle → farm, индивидуальный/групповой Recall, нативный выход из каждого инстанса и демонтаж нового CC не подтверждены этой поставкой. Ground Item не сохраняет NPC/spawn provenance для оценки добычи конкретного босса. |
| D6 | На прогоне используются не более 16 наблюдаемых ordinary и восьми элементов каталога за turn через существующий scheduler. Дополнительного worker нет. STOP ждёт рейдовые claims до общего закрытия Combat. Неподтверждённые process-local offers при рестарте не активируются. У старых сценарных охранников сохранён прежний точечный cancel. |

Основания `NOT_READY` для остальных EPIC из загруженных данных:

- 29006 и 29014 требуют специальных open-world механик.
- 25512, 29019, 29020, 29028, 29066–29068 и 29118 требуют профильного scripted admission.
- 29022, 29045–29047, 29099, 29150, 29163, 29175–29180 и 29186 имеют неподдержанные instanced или фазовые механики. Неизвестный GrandBoss получает typed reason по каталогу.

По writer audit сверены Decision publication и execution grants, stock Party/CC, Assembly routes, script/instance authority, Combat и нативный pickup, background/STORE, PvP 024 и конечный drain. К исходному набору чтения добавлены точные точки в `PhantomExecutionControlPort`, `PhantomExecutionAdmission`, `PhantomHistoricalBackgroundService`, `PhantomAutonomousFarmParty`, `PhantomPartyBackend` и `L2jPhantomPartyBackend` для handoff/возврата, `RaidBossSpawnManager`, `SpawnTable`, NPC templates и Game Knowledge для discovery, `CommandChannelInvitationService` и native death evidence для admission и исхода. Выделены 22 production-файла и пять существующих focused fixture-файлов на едином пути 025.

## K0–K7

| Gate | Факт |
| --- | --- |
| K0 | Baseline GS19944 и LS10736 в видимых окнах, MariaDB18764 на `127.0.0.1:33331`, схема `l2jmobiush5_phantom_test_131`, datadir в `.phantom-local/logs/TASK131/sql-lanes/owner-play-002/sql-task131/data`. 5000 READY, ordinary 128 уровней 2–11, scouts 32 ALWAYS, heap12 GiB, физический cap160, 200 лавок, quarantine24, один клан L0/10 членов, 0 альянсов/войн, профиль7 141343 EXP/6875 SP. Сохранённый HP=0 у 1232 offline и 0 online. Это SQL-срез, живой HP и состав World не выводятся из сохранённых значений. |
| K1 | TEST_OBSERVED. Readiness 9/9, включая ранний generic RAID, typed NOT_READY, пагинацию и разделение танка/хила. Профили Queen Ant/Zaken83 5/5. |
| K2 | PARTIAL. Recruitment 9/9, assembly consent 3/3, Decision 3/3. Отрицательный контроль осиротевшего root воспроизведён на baseline и прошёл после исправления. Новая автономная цепочка с фактическим согласием всех и штатным вступлением в отдельном native fixture остаётся непроверенной. |
| K3 | PARTIAL. Staging 6/6 и существующий явный сценарий попытки 10/10. Условия ранней Party и безопасный канал полного автоматического входа требуют собственной нативной проверки. |
| K4 | TEST_OBSERVED для raid Combat 6/6 + 14/14, включая выбор тактика и границы точной сессии, также для Party/PvP 024. Сложный бой двух Party в живом CC не наблюдался. |
| K5 | PARTIAL. Accepted loot сохранился после срока в тесте. Есть отдельные контексты RAID/EPIC без изменения checkpoint schema. Нативная квитанция добычи конкретного босса и холодная загрузка памяти после подтверждённого RAID на тестовом составе не наблюдались. |
| K6 | PARTIAL. Combat 76/76, ownership 38/38, Party 22/22, PvP 21/21, модель 023, learned escape и DB-free STOP 3/3 прошли. Raid runtime 15/16, включая новый STOP. №15 уже падает на установленном baseline, ожидает 1003, получает 1001. Он напрямую тестирует прежний порядок idle-баффа. Сохранена политика 024. Полный `ant verify`, CC lifecycle и отдельный GameServer shutdown suite содержат DB-маршруты. Для этой поставки выбраны DB-free fixtures и штатный Bartz STOP. Распределение latency активного рейда без выборки не оценивалось. |
| K7 | LIVE_OBSERVED для ordinary, прогрева, штатного STOP/START и cold load. Финальный GS 14680 достиг 128/32 с дополнительным коротким окном прогрева. 5000 READY, 24 quarantine, cap160, heap12, 200 лавок, профиль7 и 0 pending owned STORE подтверждены. Рейд, Epic и автономный CC на Bartz имеют статус LIVE_NOT_OBSERVED. |

## Сборка и сохранность

- JDK 25 скомпилировал 2462 production и 574 test inputs. `VillageMaster.java` и `ClanMember.java` взяты побайтно из baseline. Хеши локального WIP сверены до и после сборки. Неотслеживаемые WIP-тесты исключены. Штатный Ant `jar` использован для упаковки в scratch без `owner-config-apply`. Первичная упаковка и одна адресная перепаковка каталога после ошибки регистра хеша.
- Code commit `1f269ff1259ff3bc7d065b42eaf6f8ad9940b7be`. JAR `2F0ECDB91F8200AD785FFAB614C789E659332FAB31E7274CC170810B07B0A27D`. BUILD_INFO `722A8C26045A18CEABFA7DED85B777321E8E182747D2EAB22FDAC63ED263A881`. SHA-256 инвентаря исходников `71F3806517C9B3ED09BD2F4FFFBE4FDE4B5691B8A61CC0DCD44A1A7ADF9F3D3A`. Хеши каталогов сравнивались по отсортированным строкам `SHA256  имя`.
- Точка отката `D:\Backups\PhantomWorld\PHANTOM-AUTONOMOUS-RAID-EXPEDITIONS-025\r20261129-025`, 13 110 891 байт. Проверены прежние JAR `6C4C9FF5589616B219E49CAC26347E5E0C4E091449B059653229D2ECC7A6E445` и BUILD_INFO `EFB9EE415F7DAA1305B3383FD10F529167DE2918A637AEA65442DAEA9288E5C3`. Рядом `SHA256SUMS.txt` и `RESTORE.md`. SQL, learned и live конфиги исключены из rollback.
- Объём вывода превысил ориентир задачи из-за первого census SELECT: неверное смещение сериализованного поля напечатало сырые строки вместо агрегата. Для итоговых сверок использованы только агрегаты одного байта состояния и отдельные разрешённые счётчики. Сырой вывод не записывался в файлы отчёта или поставки.

## Штатная поставка на Bartz

- Прежний GS 19944 штатно остановлен. После проверки нулевого online=2 и pending owned STORE атомарно заменены только `GameServer.jar` и `BUILD_INFO.json`. GS 24876 зарегистрировался как Bartz и достиг 128 ordinary и 32 scouts. В коротком smoke ordinary имели уровни 2–8. LIVE_NOT_OBSERVED для рейда, эпика и вступления в CC.
- Наблюдались четыре штатных действия ordinary с временем тактического расчёта 0,186–0,910 мс. Профиль 509 вырос с 2523 EXP/290 SP до 2946/310. Профиль 722 после каста 1177:1 вырос с 6730/770 до 8230/940. Сохранённые значения прочитаны после STOP.
- Контрольный GS-only STOP 24876 прошёл с `requestExit=0`, `exit=0` и `stopped=true`. Для обоих STOP первый drain сообщал `deadline:population_ecology`. Встроенный финальный drain завершился штатно, после него подтверждены 0 ordinary/scouts online=2, 0 pending owned STORE и 200 лавок. Принудительная остановка не потребовалась.
- После STOP опыт v1 изменился с revision 475/473 до 479/477 для main/previous. Хеши `7DD49344E843FDA37771A00544DDE8E281E5DB1671C685304638EA796E38F5D8` и `A69234DA4AEEF53468645E8A0E0084B97DF97CB5BC1EDF6E7705B50ACE1BD238` до установки, `811F127C973986495B7FF8A9762299B9F6CCFD9E0FA01BBD4102F9132BB68375` и `114536C2A7ADB93C54E512F97D8A30E482573E36702A4BDCF2488FD4F0935E03` после контрольного STOP. Experiments 0. GeoData 203 файла и тот же сборный SHA-256 `EBE49A1A4D73352BEA54BFBB3A60C482259E0522194705C5096A3700EFFEC1D0`. 166 learned TSV продолжили штатную запись, хеш `22E8CEC80BB602007ABFAB56906246BFE34858FB6460480EA0B843751E56D29E` → `471D6317D483C74D5516E86CA05C8F79952A66946B88ED14602E0473E3A1DE92`. Хеши настроек населения, scouts, Java, JDBC и rates совпали.
- После контрольного START журнал подтвердил cold load v1 и регистрацию Bartz в 13:44:23. GS 14680 и LS 10736 в видимых окнах, SQL 18764. В первом срезе readback после загрузки сохранены revision 479/477 и те же SHA-256 main/previous. На финальном GS наблюдались ordinary-атаки. Профиль7 сохранил 141343 EXP/6875 SP.
- Финальный срез подтвердил `127.0.0.1:7777`, `:2106` и `:33331` у указанных владельцев, `error0.log` пуст. После прогрева 128 ordinary уровней 2–8 и 32 scouts. Сохранённый HP=0 у 1210 offline и 0 online. 166 learned TSV, итоговый агрегат `3AAFE5787A0BE77C514A6C02AA6A1F85450291C6C3F80246D6B72601938C6C6D`. Рабочая поставка оставлена запущенной.

## Уборка

- `D:\Temp\Codex\PhantomWorld\PHANTOM-AUTONOMOUS-RAID-EXPEDITIONS-025\r20261129-025` удалён целиком, 7211 файлов и 87 296 368 байт. Проверены точный путь, маркер, отсутствие reparse points, процессов с путём scratch и файловых блокировок. Сохранены адресная rollback-пара и короткие журналы проверок в `.phantom-local/logs/PHANTOM-AUTONOMOUS-RAID-EXPEDITIONS-025`. JVM focused тестов завершились. Отдельные сервер и БД для тестов не поднимались.

## Scope Git

- Git-команды для baseline, ancestry и статуса использованы по пакету 025. `git rev-parse --show-toplevel HEAD`, `git rev-parse HEAD`, `git rev-parse refs/remotes/origin/feature/phantom-world`, `git symbolic-ref --short HEAD`, `git remote get-url origin`, `git status --short --branch --untracked-files=normal`, `git status --short --untracked-files=all -- <пути>`, `git status --porcelain=v1 --untracked-files=normal` и `--untracked-files=no`, `git fetch origin`, `git ls-remote --exit-code origin refs/heads/feature/phantom-world`, `git merge-base --is-ancestor <baseline/фикс> HEAD`.
- Входы сборки и scope сверялись через `git ls-tree -r --name-only HEAD -- <java/test>`, `git ls-tree HEAD -- <пути пакета>`, `git cat-file blob 4386d1d489a691880213499997a8ca51a01053c8:<точный WIP путь>`, `git diff --stat -- <два WIP пути>`, `git diff --cached --name-only`, `git -c core.whitespace=cr-at-eol diff [--cached] --check -- <точные пути>` и `git diff-tree --no-commit-id --name-only -r <SHA>`.
- Для записи разрешены и использованы `git add -- <27 точных путей>`, `git commit --only -m 'phantom: add autonomous raid expedition handoff and tactics' -- <27 путей>` и отдельные `git add -- <отчёт>`, `git commit --only -m 'docs: record Bartz raid expedition 025 delivery' -- <отчёт>`. Публикация только `git push origin HEAD:refs/heads/feature/phantom-world` с отдельным `git ls-remote --exit-code origin refs/heads/feature/phantom-world`. SHA публикации и фактический remote readback приводятся в финальном сообщении.
- Mojibake-маркеры в изменённых файлах проверены. Совпадений нет.
- Escaped Cyrillic и XML escaped Cyrillic в изменённых файлах проверены. Совпадений нет.
- Общее время около 40 минут. Учёт Goal составил около 1,2 млн токенов, основное превышение связано с сырым ранним выводом census. В `.phantom-local/logs` оставлены 28 файлов 025, около 39 КБ.
