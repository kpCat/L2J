# PHANTOM-BARTZ-V2-ACTIVATION-044

4 декабря 2026, Europe/Chisinau (EET, UTC+02:00).

**DEPLOYED / ACCEPTED.** Завершены D1–D6 и K0–K7. Bartz работает на поставке 043 с V2 NATIVE shadow.

## D1 и K1 — утренний аудит Bartz 036

STATUS до поставки подтвердил GS 10964 с запуском 3 декабря в 23:37:07.235, LS 20212 и MariaDB 20424. Census 031 сверил JDBC SHA-256, 127.0.0.1:33331, схему `l2jmobiush5_phantom_test_131`, attested datadir и владельцев. Учтены 5 000 READY и 24 INCONSISTENT. Профиль 7 входит в READY по population.state и защищён состоянием INCONSISTENT по background.state. Оба статуса подтверждены штатными codecs. Поля `online=0`, `lastAccess=1795560939093`, `level=13`, `EXP=141343`, `SP=6875`, `HP=272`, `MP=280`, ревизия background 9441 и SHA-256 `00bd631a0a523c9bc4bd835444ac94e4b3adf826e5d39bb0dc3f9a1c5d6dfbbb` совпали с пакетом. Первый адресный SELECT был отклонён из-за отсутствующего поля в схеме. Подтверждение получено из `phantom_profile_components` через канонические codecs.

Observer PID 31604 завершился в 07:00:01.023. Все 438 записей принадлежат одному JVM-сегменту 036. Есть 45 успешных SQL-срезов, включая начальный и 44 valid cycles, из них 16 с экономикой. В запрошенном окне 22:00–08:00 runtime наблюдался с 23:38:42 до 06:59:50, SQL с 23:38:44 до 06:53:49. В 11 строках FARM был stale, в одной строке scouts stale, в первой строке capacity и supply отсутствовали. Первая запись открыла новый сегмент, 437 последующих помечены continuous. Повторы источника не суммировались, пропуски не заменялись нулями. Свежий срез около полудня получен отдельно.

| Канонический census | Начало 036, 23:38:44 | Ночь, 06:53:49 | Перед STOP, 12:45:32 |
| --- | ---: | ---: | ---: |
| EXP / SP | 18 695 179 / 1 400 714 | 21 334 849 / 1 626 482 | 22 541 463 / 1 724 501 |
| Сохранены online / offline | 40 / 4 960 | 128 / 4 872 | 128 / 4 872 |
| HP=0 | 1 421 | 1 589 | 1 622 |
| Уровень 8 / 9 / 10 | 104 / 47 / 28 | 213 / 51 / 39 | 244 / 57 / 38 |
| Живые с начальным долгом, число / p50 / p95 (мин) | 505 / 6 429 / 19 531 | 344 / 6 053 / 18 744 | 282 / 5 827 / 18 790 |
| HP=0 с начальным долгом, число / p50 / p95 (мин) | 458 / 6 623 / 19 983 | 477 / 6 551 / 18 184 | 443 / 6 337 / 18 128 |
| Общий начальный долг / остаток запросов (мин) | 7 610 447 / 17 036 | 6 246 591 / 14 978 | 5 456 010 / 14 063 |
| Adena / INVENTORY / PAPERDOLL | 22 196 448 / 180 368 / 20 225 | 22 844 522 / 191 854 / 20 339 | 23 024 849 / 199 082 / 20 415 |
| ≥90% слотов INVENTORY / ≥250 с PAPERDOLL | 285 / 240 | 334 / 295 | 371 / 330 |
| Владельцы durable offline shops | 200 | 200 | 200 |

Число профилей по уровням 1–13. Начало `7 1718 1287 532 554 370 346 104 47 28 5 1 1`. Ночь `7 1701 1224 549 552 366 290 213 51 39 5 2 1`. Перед STOP `5 1680 1213 546 534 377 295 244 57 38 8 2 1`. Медиана уровня 3 во всех срезах.

На одинаковых 5 000 READY за ночные 7,25 ч прирост 2 639 670 EXP и 225 768 SP, около 364 017 EXP и 31 134 SP в час. У 4 843 offline на обеих границах прирост 2 462 501 EXP и 214 934 SP, около 339 585 EXP и 29 640 SP в час. Когорта отражает online=1/2 и offline на границах замера, между ними могла быть материализация. Повысили уровень 306 профилей. У 217 HP перешёл к нулю, у 49 вырос с нуля. По соседним census наблюдались 238/70 переходов, это счёт срезов. По тем же ключам на границах продвинулись 11 заявок на 35 минут, в соседних срезах 268 продвижений на 1 401 минуту и 0 регрессий. Ключ поменялся у 1 921 профиля, квитанция у 439. Дольше всего плато в доступных контрольных данных длилось 7 ч 15 мин у профиля 3, курсор 29929558 при цели 29929560.

Между последним ночным и свежим SQL-срезами прирост 1 206 614 EXP, 98 019 SP и 180 327 Adena. У 4 748 offline на обеих границах прирост 905 862 EXP и 77 078 SP, около 154 537 EXP и 13 149 SP в час. Это интервал с разрывом в покрытии observer. Медиана Adena оставалась 5 160, p95 вырос с 7 618 до 8 667 и затем до 9 307. Каталожный вес известен у 4 756 профилей, динамический предел веса не измерялся. Ночью supply накопил 496 запросов, 8 принятых намерений и 41 завершённое действие обслуживания. Источник предметов, targeted purchase и spoil из этого среза не устанавливаются.

| JVM-счётчики 036 | Smoke 036 в 23:43:45 | Последний ночной источник | Свежий runtime |
| --- | ---: | ---: | ---: |
| CONTINUATION, окна / последующие NORMAL победы | 30 / 54 | 1 093 / 1 793 | 1 557 / 2 619 |
| REST, оплаченные минуты | 140 | 5 291 | 7 311 |
| Scouts active / materialized / moving | 32 / 32 / переменно | 31 / 31 / 28 | 32 / 32 / 30 |
| Scout legs complete / новые PROVEN | — | 64 675 / 738 | 116 991 / 1 555 |
| PROVEN / завершённые journeys | — | 612 814 / 17 887 | 613 631 / 18 160 |

Последняя свежая строка FARM за ночь в 06:57:39 содержала 18 322 накопленных NORMAL победы, +18 319 от первого видимого счётчика. BLUE показал 10 побед (+9 от первого видимого значения) и 2 633 ухода. RED показал 1 524 ухода, поле побед отсутствовало. Дельты NORMAL EXP/SP +2 536 202/+217 220 и lost units +311 978. SETTLEMENT_FAILED, часть отказов и поражений не представлены числом. Оплаченные минуты модели и сохранённый EXP/SP измерялись независимо.

Бюджет HISTORICAL_FARM вырос на 407 040 000 мс, модель на 100 730 876 мс (24,7%), неиспользованное время на 306 309 124 мс (75,3%). Из остатка 230 577 094 мс связаны с RESOURCE_RESERVE, +4 995 остановок. К ночной границе накоплены 1 063 ALTERNATIVE_LIMIT, 401 LEVEL_UP, 129 NO_FRESH_OPPORTUNITY, 126 DEAD и 61 TIME_BUDGET. CONTINUATION накопил 8 930 385 мс модели. REST накопил 4 639 минут FARM того же запроса, 28 106 отказов UNATTESTED и 194 ADMISSION. 036 подтверждает повторные оплаченные победы и рост сохранённых EXP/SP и уровней. Основные остатки времени в видимой модели приходятся на reserve, а в каноническом срезе видны долгие плато и рост числа HP=0.

Очередь допуска была на 64 местах в 429 срезах. Длиннейшая непрерывная серия с 64 шла с 23:40:44 до 03:44:07. Максимальный наблюдённый возраст головы 171 с. К 06:59:31 накоплены 1 404 granted, 881 handoverGranted, 321 queuedStore и 155 633 queueFull. Scouts дали 29–32 active/materialized, медиана 32, в движении 4–31, медиана 26. CPU JVM медиана 5,6%, максимум 14,3%. Heap медиана 7,73 ГиБ, максимум 11,44 ГиБ. Очередь путей 0–1, накопленный пик 4. GC 56→4 252.

Для сравнения сегмент 030/032 с PID 25256 (21:20→06:55) дал +674 899 EXP, +40 486 SP и 1 232→1 196 HP=0. Сегмент 035 с PID 25000 (22:50→23:31) дал +2 064 462 EXP и +188 414 SP. Папка 035 содержит 49 записей, включая переход в отдельный JVM-сегмент. Разные окна и исходные состояния не позволяют оценить причинный эффект из сравнения.

## D2 и K2 — learned

В точном Git allowlist 167 путей. `experience-v1.previous` прочитан и сверён локально. После STOP с закрытым writer два чтения SHA-256 и сверка копии подтвердили 168 файлов на 46 994 337 байт. SHA-256 манифеста `B03D72EA490F37C191E4FE563915D9E0A73487A0D352BC0D1E4D81210215F72A`. Проверены SHA-256 TSV, GeoData fingerprint `46b8d2d574d0b6c48dcd84a5163c2953d227f9f36207bf769cbf26ead0b6a80c`, SHA-256 и CRC32C обоих V1. Сравнение с `353c75df0a74d44508c2eafefde4d0f5ee69de7b` подтвердило сохранность прежних PROVEN, подтверждённых прибытий, journeys, V1 ключей и квитанций. PROVEN 612 076→613 642, arrivals 1 236 393→1 274 265, завершённые journeys 17 724→18 202. Вытеснены 462 неподтверждённых ребра без прибытий в заполненных шардах. Записи вращаемого scout witness 3 333→3 280, выделенные регионы 203→203.

Выбран `experience-v1.bin`, 295 036 байт, ревизия и receipts 2 363, shared 303, personal 1 672, профили 389, experiments 0, CRC32C `e303a68f`, SHA-256 `378a9926591ee51a74827d28b761edfbea3be476015ff94505367ce161016a63`. `.previous` прошёл CRC32C `4d47d212`, ревизия 2 361. Базовый Git V1 имел ревизию 2 196.

Learned-only commit `651ff40a337bb3e57bac288cd68f567e784a5b64` изменил 161 путь. До commit Git index совпал с raw blob ID по всем 167 путям. Коммит опубликован отдельным обычным push, точный SHA подтверждён `git ls-remote`. Живые learned остались на месте.

## D3 и K0 — кандидат и откат

HEAD и свежий origin до STOP совпали с `398152ec48357af93c508a302255e342a00b0796`. Проверены предки 042 и `353c75df…`, восемь файлов пакета, все payload из обоих списков кандидата, девять tested input из checkout и точный diff stock scripts. Единственный изменившийся scripts-путь от 036 к 043 — `handlers/skill/effects/Summon.java`. JAR 036 с SHA-256 `6106B26298E31CDEADC14B147CDD348C9BF670250F48067C4B8758690F72B386` и установленный скрипт с SHA-256 `37AD8C40CB1F3A53BC7160C8657D3F1D557B55896F59AD7E90A8013FE98BEABC` подтвердили смешанную пару, несовместимую при следующей компиляции. Javac проверен в 043.

Rollback расположен в `D:/Backups/PhantomWorld/PHANTOM-BARTZ-V2-ACTIVATION-044/g044`. Сохранены JAR 036, фактический скрипт 042, исходные java.cfg и BUILD_INFO.json и отдельный совместимый скрипт 036 с SHA-256 `492EB66A847313EC1C84E8110D66E868D7B4E7E8C14D4DB60484A76A5E34631F`. `RESTORE.md` задаёт порядок возврата совместимой пары с сохранением learned. Папка V2 до старта отсутствовала.

## D4 и K3 — поставка

STOPGS.cmd завершился кодом 0 за 42,7 с. В 12:54:35.829 журнал подтвердил final subsystem drain `stopped=true`. Квитанция `knowledgeSaved=true` совпала с PID, временем запуска и nonce прежнего GS. Порт 7777 освободился, writer geo стал доступен без конкурирующей блокировки. Первую замену файлов отклонил PowerShell при преобразовании пустого аргумента File.Replace. Хеши всех четырёх файлов остались исходными. Замена продолжилась в том же закрытом окне с проверкой SHA-256 до и после. Второй STOPGS не понадобился.

| Файл | После поставки, SHA-256 |
| --- | --- |
| GameServer.jar, 13 679 413 байт | `9CBA7B835241CA3732D35CF5C9D4330009D8D3EE80788528A81146E20DDA8772` |
| Summon.java, 3 701 байт | `37AD8C40CB1F3A53BC7160C8657D3F1D557B55896F59AD7E90A8013FE98BEABC` |
| BUILD_INFO.json | `6339F64FD77DAFB6BCA02FD03F61C8F592EB13658C5C0E4B4F62FC9F80371020` |
| game/java.cfg | `E9E99634F3ACF2B299C24332EEC8C057C2355BD4CA6059854D2BAD5FD31D4FD9` |

Установленный Summon.java совпал с кандидатом побайтно. Исходные SHA-256 BUILD_INFO `DE005244A0A58CBE03D9B6D313938FDC2B25EF93E0D04F5D60B104442836E894` и java.cfg `146D9EB9837872A3109F27A5BC68316B177D2DF59883F72512C2F342C99FB833`. Сохранены `-Xmx12g -Xms2g` и legacy TRAIN OFF. Добавлены `knowledgeV2.shadow=true`, `knowledgeV2.linkedAttacks=true` и абсолютный `knowledgeV2.directory` под dist. Java property probe подтвердил разбор пути. Бинарное происхождение в BUILD_INFO закреплено за 043.

STARTGS.cmd завершился кодом 0 за 84,1 с. GS `30912` стартовал в 12:55:17.268 и зарегистрировался как Bartz в 12:56:39.480. Загружены 306 scripts и 200 offline traders. STATUS после STARTGS обнаружил старый SHA-256 java.cfg в локальном операторском config-hashes.json. Владелец отдельно разрешил обновление одного pin. Исходный манифест сохранён в rollback. Новый файл отличается только одним SHA-256. Повторный STATUS вернул код 0 без перезапуска. LS `20212` (UTC ticks `639318939957280470`) и SQL33331 `20424` (`639318939785010916`) сохранили идентичность. tasklist подтвердил окно Mobius - GameServer в Console session 1.

SHA-256 актуального rollback `SHA256SUMS.txt` — `6A49F12A53C451D40366130A8233323B19DE70A55FEED5B518476CDA41DE1F59`. SHA-256 исходного и обновлённого операторского манифеста — `DB916D06FCB4AE548095DC6737BB2B2F1EE400070FCEB4ACF4EA942CB59871BE` и `EDDE8474249382B64FF0C53181410C91296AB871EE23E5A8670060015DF1E937`.

## D5, K4–K6 — live smoke

Два среза после прогрева подтвердили 5 000 READY, 24 INCONSISTENT и 200 durable shops. В каждом были 128 ordinary и 32 active/materialized scouts ALWAYS из 32. Физический cap 160, движение 27→23, legs 892→1 082, записанные STORE scouts 9→12, journeys 18 211→18 215. Счётчик queuedStore у допуска оставался 0 на обеих границах. Он относится к накопленному допуску, а успешное завершение старого STORE подтверждено отдельной квитанцией STOPGS. Профиль 7 повторно прошёл сверку обоих состояний, всех полей, ревизии и SHA-256. Совпали 16 защищённых файлов и инвентарь 203 геотайлов. GeoEngine загрузил 203 региона. Rates EXP/SP 3/5 и legacy TRAIN OFF сохранились. Лог нового GS не показал SEVERE, linkage и ошибок V2. `error0.log` имел 0 байт.

| Наблюдение после прогрева | 13:02:22.695 | 13:03:27.750 |
| --- | ---: | ---: |
| EXP / SP всех READY | 22 734 578 / 1 740 301 | 22 771 759 / 1 742 831 |
| HP=0 | 1 604 | 1 605 |
| Ordinary + scouts | 128 + 32 | 128 + 32 |
| PROVEN по trainer | 613 647 | 613 647 |
| Обновление ACTIVE | 13:01:56.047 | 13:02:56.061 |
| V2 offered / accepted / committed | 13 / 13 / 6 | 15 / 15 / 7 |
| V2 rejected / duplicate / queue / pending | 0 / 7 / 0 / 0 | 0 / 8 / 0 / 0 |
| V2 NATIVE skill / basic | 4 / 2 | 4 / 3 |
| V2 active bytes | 297 668 | 298 212 |

Между двумя прогретыми срезами у тех же 4 871 offline на обеих границах прирост 36 128 EXP, 2 490 SP и 6 080 Adena. По тому же ключу запроса продвинулись 29 профилей на 47 минут. У 10 изменилась квитанция. На полном отрезке 12:57:08→13:03:27 у 4 870 stable-offline прирост 74 619 EXP, 4 820 SP и 11 320 Adena. Продвинулись 18 тех же запросов на 31 минуту и 20 квитанций изменились. Это сохранённый прогресс на коротком smoke, с обычными переходами между offline и физическими слотами.

V2 version 1, OPEN/ACTIVE, boot `47f44cb5-ecbb-4b3a-a9b3-9baf67a78573`, lineage `6d74966b-f42a-48e3-b03f-f1ef20e1620d`, fingerprint `31025f81eba7454bb015a7c5f0b4d7a7df6136e8d3e35ed71d846969af67cd1a`. PID и время запуска совпали с новым GS. `IMPORTED` закрепил выбранный финальный V1 2363 с точными SHA-256, CRC32C, shared, personal и 2 363 sample keys. Побайтово проверены префикс SHA-256 и полезная нагрузка архива длиной 295 068 байт. SHA-256 архива `41e684b128eea817947e257974cd12bb30acb1c606b5fd8c934ccc4549c21e45`. Маркер lineage прошёл проверку magic, UUID, pin и CRC32C `11624f6f` с fingerprint. Чтение не открывало live writer lock. V1 продолжил сохраняться, текущий 2370 и previous 2368 прошли CRC32C, архив остался на 2363.

Первый ACTIVE в 12:55:56 показал 0 NATIVE. В 12:58:56 записаны 3, затем 6 и 7 в двух прогретых срезах. Это накопление при обычной работе Bartz. Старый импорт V1 не входит в счётчик. На этом окне не было естественного owner/servitor/pet commit. Тестовые 8 NATIVE из 043 считаются отдельно. V2 остаётся в shadow, множитель V1 продолжает участвовать в боевых решениях.

## D6 и K7 — публикация и границы

Изменения Git ограничены отдельным learned-коммитом и этим отчётом. Повторная проверка дерева learned-коммита подтвердила все 167 raw blob ID. Штатный источник GS в BUILD_INFO остаётся `398152ec…`. Пакет не требует пересборки кандидата, дополнительного цикла или отката. MAIN3308, Computer Use, Attach и 045 имеют статус NOT_RUN. Bartz оставлен работающим. Прежние папки observer и готовый кандидат сохранены. Повторный SHA-256 исходного `samples.jsonl` 036 `998B19722A540517E608B5D8E52E2A98C8CF56A4250C31D850D15A2D4E710839` совпал с первым измерением.

Git использован в рамках D1/D2/D6. В командах ниже `$m` означает `L2J_Mobius_CT_2.6_HighFive`, `$snapshot` и `$allowlist` относятся к изолированному снимку после STOP, `$report` указывает только на этот отчёт.

```powershell
git rev-parse --show-toplevel
git symbolic-ref --short HEAD
git worktree list --porcelain
git for-each-ref --format='%(refname:short) %(objectname:short)' refs/heads refs/remotes/origin
git status --short --branch --untracked-files=normal
git ls-remote --exit-code origin refs/heads/feature/phantom-world
git merge-base --is-ancestor <042-or-baseline-knowledge> HEAD
git rev-parse HEAD <source-or-exact-blob>
git ls-tree -r --name-only <ref> -- <task-or-learned-paths>
git ls-tree <ref> -- <paired-script>
git ls-tree -r <learned-commit> -- <two-learned-roots>
git diff --name-only <baseline> <target> -- <exact-scope>
git diff --cached --quiet
git diff --cached --name-only
git diff --cached --name-status
git ls-files --stage -- <two-learned-roots-or-java.cfg>
git -c core.autocrlf=false check-attr -a -- <exact-learned-files>
git -c core.autocrlf=false archive --format=tar <learned-baseline> -- <two-learned-roots>
git hash-object --path=<tested-input> -- <tested-input>
git hash-object --no-filters --stdin-paths
git -c core.autocrlf=false --work-tree=$snapshot add --pathspec-from-file=$allowlist
git -c core.whitespace=cr-at-eol diff --cached --check -- <two-learned-roots>
git -c core.autocrlf=false --work-tree=$snapshot commit -m 'Save Bartz learned knowledge before V2 activation (044)'
git add -- $report
git diff --cached --check -- $report
git commit --only -m 'Report Bartz V2 activation (044)' -- $report
git push origin HEAD:refs/heads/feature/phantom-world
```

Mojibake-маркеры проверены в отчёте и добавленном тексте RESTORE.md.

Escaped Cyrillic и XML escaped Cyrillic проверены отдельно в обоих файлах.

Scratch `D:/Temp/Codex/PhantomWorld/PHANTOM-BARTZ-V2-ACTIVATION-044/g044` удалён после сверки marker, пути, отсутствия reparse points и writers. Удалены 365 файлов, 127 659 177 байт. В rollback остались 9 файлов, 13 370 891 байт, с точной безопасной парой 036 и исходными метаданными. Тестовых процессов и блокеров уборки нет. Активны штатные GS, LS и MariaDB Bartz. Подтверждение отчётного коммита в origin выполняется отдельным readback после обычного push.
