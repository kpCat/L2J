# Академия 070 — автономная учебная программа

**AUTONOMOUS_CURRICULUM_ARMED_WAITING_069 · NO_DEPLOY**

11 декабря 2026, EET. Ветка `feature/phantom-world`, baseline
`0ac589e863dccabc77ecce99b66ccd79b988ee8f`. Восемь файлов пакета сверены
по размеру и SHA-256. Свежий `fetch`, ancestry и независимый `ls-remote`
подтвердили исходную ветку.

## Фактическое состояние

Супервизор 070 PID **19880**, запуск 20:06:31 EET. Маска `0xFF`, приоритет
`BelowNormal`. Наблюдались heartbeat 20:06:35, 20:06:56 и 20:07:36 EET.
Последний из этих снимков показал **5 712** заданий и **204** строки текущей
оценки действующего курса 069. Координатор 069 PID **34632**, монитор PID
**7548**. Время запуска координатора совпадает с lease. Дедлайн 069 —
11 декабря в 22:06:09 EET, SHA-256 манифеста
`f75a1c96ad067f46f11d073d607067472c6c13562446ee46d9693ba191268a3b`.
Манифест, квитанции, операторские правки и дедлайн сохранены.

Постоянная страница
[ACADEMY-PROGRESS.html](../../../dist/learned/combat-academy/ACADEMY-PROGRESS.html)
работает локально. На момент приёмки 070 ожидает штатного terminal 069.
Фактический Verify/Evaluate, зачисление вклада и первый нативный сегмент 070
будут возможны после этого события. Срок полного покрытия неизвестен.

## Продолжение и свидетельства

- После штатного terminal, выхода координатора и освобождения старого
  мониторного lock супервизор запускает исходный `Invoke-CombatAcademy062.ps1`
  с `Verify`, затем `Evaluate`. Контрольная точка 069 должна совпасть с
  подтверждённым вкладом в начальном индексе 070.
- GameServer SHA `98c60ef3b0e0e2bab8977e37872e054471e6a1dd6708a3b538d3c257e14771ce`,
  stock SHA `66294ef8d080699275f711690fc240abede06affbb04a8f97868342372d1f9d5`.
  Исходный trainer SHA `0df01abee61d7be3bdfb73ef6f982d40905f1d4b37bd9bb61704a84f973f6ebf`.
  Trainer 070 SHA `40daf4bcb2c41ccf438190f9dd06f544b1208904606e69133c933e516694299b`.
  Изолированная сборка обновила оркестрацию, хранилище и проверку 070 поверх
  trainer 069. Сравнение записей JAR подтвердило побайтное равенство
  остальных классов, включая worker, recipe codec, adaptive planner и BLIND.
  Протокол `ACADEMY_070_ADOPTION/1` связывает старые и новые pins.
  Исходный вклад и FIT-архив переходят в `source069` после проверки
  с исходными контрольными суммами.
- Каталог содержит **319 108** ID и **26** отдельных BLIND-сцен.
  Подготовлено **1 247** частей, до 256 целей в части. Хеш каталога
  `2296d961dfbd8cdbde9c5ee61e4967586344684194b65a2554154a09f14df88a`.
  Сегмент читает свою часть и её последнее состояние. Сохраняются оригинальные
  рецепты, длительности, membership семян, связи родительских состояний,
  замороженный baseline и отдельный вклад каждого проверенного сегмента.
- Внутренние пределы сегмента составляют 4 096 заданий, 24 часа, 8 ГиБ и
  четыре workers. Следующий сегмент открывается после фиксации вклада.
  Индекс проверяет совпадение предшественника и принимает один новый
  указатель атомарно. Ручной STOP, диск, нехватка памяти и ошибка
  требуют решения оператора.
- Цель закрывается при прямой независимой проверке, проверенном переносе
  или подтверждённом нейтральном результате. Discovery закрывается после
  проверки обнаруженных продуктов. Отказ BLIND, конфликт и исчерпание
  попыток остаются отдельными исходами. Отсутствие маршрута при наличии
  пробелов даёт `BLOCKED_REQUIRED_GAP`.

## Проверки

| Проверка | Результат |
| --- | --- |
| JDK25 / Ant 1.10.17, `Invoke-CombatAcademy070.ps1 Prepare` | Exit 0. Физический scratch, подготовленные входы, DB-free. Повторное использование каталога вызвало предупреждение штатного ThreadPool о закрытии неинициализированного пула. |
| `AcademyProgram070Checks` | Exit 0. Три стадии, два атомарных перехода, отказ при повторе и устаревшем предшественнике, обязательный пробел сохранён. |
| `AcademyAdaptiveChecks` | Exit 0. Независимые FIT/QUAL/BLIND, 72 уникальных блока, проверки replay и компонентов в fixture. |
| `Test-CombatAcademy070.ps1` | Exit 0. Последовательность Verify/Evaluate/adopt, два решения rollover, STOP, отказ при дисковом терминале, четыре замера CPU ниже 80%, проверка свежести heartbeat. Это fixture с управляемыми наблюдениями. |
| Фоновый `StartProgram`, `Status` | После исправления видимости функции наблюдатель запустился. Второй одновременный экземпляр получил ожидаемый exit 1. Проверен корректный разбор даты JSON и фактическое обновление HTML. |
| Реальный терминальный переход и нативные сегменты 070 | Ожидают штатного завершения 069. Fixture-квитанции отсутствуют в рабочем журнале. |

- Mojibake-маркеры в изменённых файлах проверены отдельным поиском.
- Escaped Cyrillic и XML escaped Cyrillic в изменённых файлах проверены
  отдельным поиском.

## Эксплуатация и сохранность

```powershell
$op = '.\L2J_Mobius_CT_2.6_HighFive\tools\phantom-runtime\Invoke-CombatAcademy070.ps1'
& $op Status
& $op StopProgram
& $op ResumeProgram
```

Холодный запуск после перезагрузки выполняется явным `ResumeProgram`.
Ресурсный Resume сверяет контрольную точку, владельца, pins и четыре
замера CPU строго ниже 80% с интервалом 20 секунд. Резерв диска 20 ГиБ.
Ручной Verify/Evaluate и порядок запуска описаны в
[руководстве оператора](../academy/OPERATOR.md).

Активный scratch
`D:\Temp\Codex\PhantomWorld\PHANTOM-ACADEMY-AUTONOMOUS-FULL-CURRICULUM-070\run070`
занимает около **225 МиБ**. Сохранены физические входы, JAR, receipt
подготовки, исходники изолированной сборки и малые диагностические логи.
Авторитетный каталог в dist занимает около **117 МиБ**. Fixture двух
смен индекса удаляет свой временный каталог после выхода. Резервных копий
и SQL-операций не было. Активный scratch 069 и его точные JAR сохранены
для терминального Verify/Evaluate. Cleanup-блокеров нет.

Bartz061 GS PID 25544 и LS PID 34224 сохранили время запуска. Хеши
`GameServer.jar`, `LoginServer.jar`, `BUILD_INFO.json` и `game/java.cfg`
совпали с защищённым снимком. Academy consumer OFF. Geo/V1/V2/SIM,
локальные правки 069 и архивы сохранились. Scope публикации ограничен
11 файлами операции, сборки, Java, проверок и документации Академии.
071 не начата.

## Git

В исходную сверку вошли `git rev-parse HEAD`, `git symbolic-ref --short HEAD`,
`git status --short --untracked-files=normal`, `git worktree list`,
`git for-each-ref --format='%(refname:short) %(objectname)' refs/remotes/origin/feature/phantom-world`,
`git rev-parse --verify '0ac589e863dccabc77ecce99b66ccd79b988ee8f^{commit}'`,
`git merge-base --is-ancestor 0ac589e863dccabc77ecce99b66ccd79b988ee8f HEAD`,
`git fetch --no-tags origin refs/heads/feature/phantom-world` и
`git rev-parse HEAD FETCH_HEAD`. `git status` и `git diff` по точным путям
отделили правки 069 и другие рабочие файлы от области 070.

Область 070 включает `Invoke-CombatAcademy070.ps1`,
`Test-CombatAcademy070.ps1`, `Academy070Build.xml`, `AcademyCampaign.java`,
`AcademyCourseStorage.java`, `AcademyRepository.java`, `AcademyProgram070.java`,
`AcademyProgram070Checks.java`, `academy/OPERATOR.md`,
`PHANTOM_CURRENT_STATUS.md` и этот отчёт. Точный список передаётся в
`git add -- <пути 070>` и `git commit --only -m "Add autonomous combat academy curriculum 070" -- <пути 070>`
после проверки индекса. Доставка использует обычный
`git push origin HEAD:refs/heads/feature/phantom-world` и независимый
`git ls-remote --exit-code origin refs/heads/feature/phantom-world`.
