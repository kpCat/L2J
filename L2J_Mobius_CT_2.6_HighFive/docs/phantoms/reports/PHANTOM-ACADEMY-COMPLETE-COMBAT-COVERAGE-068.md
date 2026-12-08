# PHANTOM-ACADEMY-COMPLETE-COMBAT-COVERAGE-068

08.12.2026 · `feature/phantom-world` · baseline `e15f577086aa926e7a80ca94f36dcbc143d7987b`.

**PARTIAL.** Точные сценарии подключены к нативному исполнению. Полный курс остаётся закрыт. `NO_DEPLOY`, `COURSE_NOT_STARTED_BY_DESIGN`, `TRAINING_QUALITY_NOT_EVALUATED`. PK, карма и Олимпиада отложены. [Машиночитаемая сводка](../academy/coverage-068-summary.tsv)

## D1–D6

| Этап | Что реализовано | Что остаётся |
|---|---|---|
| D1 | Dry зафиксировал 103 профессии, 4 271 законную пару профессия/уровень, 65 965 определений рангов, 128 255 компонентных связей, 38 236 условных рецептов и 1 198 связанных рецептов. У 12 рангов `5760` и `5397` найден нативный слот состояния. Добавлено наблюдение установки, длительности и завершения через идентичность `BuffInfo`, включая привязку к подтверждённому родительскому обработчику. | 2 050 строк остаются `UNRESOLVED`. Полнота их источников, провайдеров и потребителей не установлена. Проверена привязка определения `5760`. Срабатывание его связанного источника в бою осталось за пределами smoke. |
| D2 | Точные уровни игроков, шаблон и собственный уровень каждого NPC. Dry содержит 81 направленный размер для PvP и 81 для PvE. В нативной сцене PvP допущены 12/16 против 14. В бою PvE наблюдалось исполнение против двух NPC, выбранных вне прежнего диапазона. BLUE и RED проходят общий нативный admission. Приватный roster поддерживает точные тела рейдов и штатных миньонов. | Для 29001 и 29006 отказано по границам roster. Тела 23 GrandBoss и 340 RaidBoss учтены в dry. Уникальные фазы и скриптовые миньоны требуют отдельного приватного lifecycle. Например, Baium делит восстановление, таймеры, вызов архангелов и перезапуск с глобальным `GrandBossManager`. Приёмка не регистрировала этот обработчик. Все роли, чемпионы и фазы не исполнялись в smoke. |
| D3 | Программа предварительных кастов закрепляет точного владельца, получателя, ранг и порядок. Допуск проверяет реальную книгу, цель и условия. Для Might `1068:1` установлен нативный эффект союзника и наблюдался рост P. Atk с 34,5605 до 37,0853. Подтверждён также старт PvE без программы статусов. | Полного генератора законных buff/debuff-профилей нет. Комбинации, refresh/dispel, питомцы, clan/subclass и instance-only источники остаются неполными. |
| D4 | Точные ID предметов, заточка по доступности штатных шагов, атрибуты из нативного камня, ID красок, конечные запасы и отдельный выбор `NONE/SS/SPS/BSS`. Со штатным Plated Leather 398/418/2431 проверены +4 STR, −1 CON и пассивный бонус 3615 на +6. PvE измерил списание 10 зарядов. | Dry пометил 5 998 шаблонов, 318 вариантов частичного/полного набора, 156 вариантов +6 и 364 сочетания оружия, грейда и режима зарядов как кандидатов. Законность определяется при нативном допуске. Исчерпывающие SA/options, конкретные augmentation, доступность всех предметов и редкие условия ещё открыты. |
| D5 | 16 087 детерминированных строк `SCENE` проверены двусторонним кодеком. Старый формат job и отдельный seed подготовки читаются как прежде. Штатный fixture 067 подтвердил 72 отдельных блока FIT/QUAL/BLIND, компоненты, политику, replay и продолжение. Будущий путь курса адресно проверяется по привязанному модулю, каноническому пути и маркерам. Фикстура приняла точный путь и отвергла общий каталог курсов. | Очередь 067 ещё не планирует новые точные сцены как полный адаптивный курс. Зачисление native-наблюдений из нового набора в единый многопродуктовый курс остаётся открытым. В production-репозиторий курса записей не было. |
| D6 | Финальная физически изолированная сборка и компактный DB-free QA завершились с кодом 0. Нативный бой PvE дал 37 квитанций и закончился по лимиту времени. Оператор 068 отклонил StartCourse до создания курса. | Условия `READY_FOR_FULL_SCOPE_COURSE` не выполнены. Статистика качества, побед и новые qualified rows не оценивались. |

При baseline найдено 2 075 компонентных строк `NO_MEASURED_HANDLER`. Двенадцать привязок теперь описывают реальное нативное состояние. Для ещё 13 строк установлен путь источника или потребителя. `391` используется для допуска к Command Channel, `629` — для поиска сокровищ в Rabbits, девять рангов `932` относятся к StarStones. `3511` расходится с моделью «эффект в ранге», поскольку его бонус идёт из `ArmorSetData`. Нативный Critical Anger `3025:1` вызывается оружием через `Skill.activateSkill`, где отсутствует HP-дебит обычного каста. Его нельзя учитывать как списание HP. Этот аудит не меняет остаточные строки на `EXCLUDED`.

## K0–K7

| Gate | Результат |
|---|---|
| K0 | Локальные HEAD, ветка и remote совпали с baseline. Два свежих `fetch` и независимые `ls-remote` дали ожидаемый SHA. Все восемь записей `MANIFEST.json` совпали по размеру и SHA-256. |
| K1 | PARTIAL. Stock graph, привязки для нативных слотов и адресный аудит. 2 050 компонентов остаются открытыми. |
| K2 | PARTIAL. Dry размеров и точных шаблонов, нативные неравные уровни и бой PvE. Боевой цикл уникальных epic-скриптов остаётся открытым. |
| K3 | PARTIAL. Применение и потребление Might подтверждены. Матрица условных и связанных источников и полные профили остаются открытыми. |
| K4 | PARTIAL. Точный paperdoll, нативный бонус и расход. Полный допуск вариантов и их скрещивания остаются открытыми. |
| K5 | PARTIAL. Детерминированный dry, совместимый кодек, неизменённая выборка 067 на fixture и guarded путь. Общая адаптивная очередь ещё не принимает полный объём 068. |
| K6 | JDK 25 / Ant `jar combat-trainer` в одном физическом shadow, exit 0. `AcademyCoverage068Checks` и вызванный им `AcademyAdaptiveChecks`, exit 0. |
| K7 | Отчёт, сводка покрытия и операторский контракт сохранены в scope 068. Длительные курсы и 069 не запускались. Прямая публикация в feature предусмотрена пакетом, итоговый SHA и независимый readback приводятся в сообщении оператору. |

## Повторение QA

`Invoke-CombatAcademy062.ps1 Prepare -RunRoot <fresh-068-run> -Revision <commit>` экспортирует stock и исходники на физический shadow. На первой компиляции кандидата были обнаружены неверный тип при проверке `isForceEquip` и пропущенный импорт, exit 1. При доработке аудита компилятор обнаружил ошибку кавычек, exit 1. Исправления пересобраны в том же shadow командой `java -Dant.home=<ant> -cp <ant-launcher.jar> org.apache.tools.ant.launch.Launcher -f <shadow>/build.xml -Dlibs=<input-libs> -Dbuild=<owned-build> jar combat-trainer`. Команда завершилась с кодом 0 за 48 с. Финальный JVM-вызов `AcademyCoverage068Checks <shadow-game> <run>` использовал те же параметры изоляции и classpath, которые передаёт `Check`. Короткий сценарий возвратил `EXACT_NATIVE_SETUP_OK`. PowerShell parser и guard `StartCourse` проверены отдельно, guard вернул ожидаемый exit 1 до создания курса.

| Артефакт | SHA-256 |
|---|---|
| Приватный GameServer.jar | `61c808854845121f6635bd74ebd7aaa8d6468b6765db9726039811aab5c9a83a` |
| Приватный PhantomCombatTrainer.jar | `9d13112f1aaf693c4a87061d58b19a6b12d48a3015960aa35091afe2ba79f9b7` |
| Stock pin | `5da8d36bfd70feb972d488cff84eb28010b1c0c8b47f40f580a9980b0ac1a40e` |
| coverage-068.tsv | `71decfb2f818888d67d7e5eea0e334b5e182d190346bc933fcc85fc0f4ae4ef1` |
| stock-capabilities.tsv.gz | `b72579fe52e96c7df447d0ab62d13a1aca0602ccb4a8ce9d452dfffb4ceeec15` |

## Сохранность и уборка

Файлы Bartz061 в `dist` сверены с зафиксированным baseline `f2e8a7c33dff37d7409d8b3e741147d5e7595276`. SHA GameServer.jar `b761592bfea373bbb6a97282a96090fabd52473fb5428487afecbe559fdf48e6`, LoginServer.jar `e30a5cae1536134d5f266fd91cdea1da4bfd9df5002431a16ac0ea9bb9a4b501`, BUILD_INFO.json `334c2ac5bb4b85f72ac4ffafd1c5de823fccf2e282378a8080a99ee8c670aa46`, game/java.cfg `58f43f6edda14e3611ececb2cee59cd665dcc20cd8be0f34b20964c451e17a8b`. Времена запуска процессов GS 25544, LS 34224 и SQL 19068 совпали. Академия оставлена выключенной. MAIN3308, SQL-запись, deploy, HotSwap, Attach и Computer Use не использовались. V1/V2/SIM, прежние handoffs и WIP не входили в список записи.

Управляемый scratch `D:\Temp\Codex\PhantomWorld\PHANTOM-ACADEMY-COMPLETE-COMBAT-COVERAGE-068\qa068`. Создан и удалён один физический shadow с 12 369 файлами, около 223,3 МиБ на момент очистки. Проверены маркер, точный канонический путь, reparse points, отсутствие процессов run и возможность открыть все файлы без конкурирующих владельцев. Каталог удалён. Остались отчёт и компактная сводка в Git. Временные данные, собственные активные процессы, резервные копии и блокеры уборки отсутствуют.

## Git и текстовые проверки

Пакет разрешает read-only аудит ветки, свежий fetch, адресный commit и обычный push. Использованы `git rev-parse HEAD`, `git symbolic-ref --short HEAD`, `git for-each-ref --format='%(refname:short) %(objectname)' refs/heads/feature/phantom-world refs/remotes/origin/feature/phantom-world`, `git worktree list --porcelain`, `git status --short` с ограничениями для рабочего дерева и точного списка путей, `git status --porcelain=v1 --untracked-files=no` для подсчёта отслеживаемых изменений, `git merge-base --is-ancestor e15f577086aa926e7a80ca94f36dcbc143d7987b HEAD`, `git fetch origin refs/heads/feature/phantom-world` и `git ls-remote --exit-code origin refs/heads/feature/phantom-world`. Prepare использовал `git rev-parse --verify <revision>^{commit}`, `git ls-tree --name-only -r <revision> -- <entry>`, `git ls-tree --name-only <revision>:<module>/dist/game/data`, `git ls-tree -r <revision> -- <archive paths>` и `git archive --format=tar <revision> -- <archive paths>`.

Адресная публикация использует `git -c core.safecrlf=false -c core.whitespace=cr-at-eol diff --check -- <scope>`, `git -c core.safecrlf=false add -- <scope>`, `git -c core.whitespace=cr-at-eol diff --cached --check -- <scope>`, `git -c core.safecrlf=false commit --only -m "Extend native Academy exact combat scenarios for 068" -- <scope>`, `git push origin HEAD:refs/heads/feature/phantom-world` и независимый `git ls-remote --exit-code origin refs/heads/feature/phantom-world`. Список включает инструменты Academy trainer и operator, нативные `AcademyEffectTrace`, `EffectList` и `AcademyMechanics`, четыре документа Академии, компактный TSV и этот отчёт.

- Mojibake-маркеры в изменённых файлах проверены по полному списку.
- Escaped Cyrillic и XML-формы в изменённых файлах проверены отдельной командой.
