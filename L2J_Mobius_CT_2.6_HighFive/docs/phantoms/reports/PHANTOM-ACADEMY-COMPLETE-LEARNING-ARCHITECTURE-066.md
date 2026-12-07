# Академия High Five 066

**Инженерный статус — `IMPLEMENTED_READY_FOR_FUNCTIONAL_QA`.** Исходная ревизия `c9cd4a040cc03d811d9e2838694b0c5c7ff81b95`, ветка `feature/phantom-world`. Предмет поставки — исходники и оператор для отдельной функциональной приёмки. Результаты обучения и эксплуатации — `COURSE_NOT_STARTED_BY_DESIGN`, `TRAINING_QUALITY_NOT_EVALUATED`, `PRODUCTION_NOT_DEPLOYED`.

## Реализация

| Этап | Изменения и границы |
|---|---|
| D1 | Прочитаны пакет 066, текущий статус и правила High Five, исходники 061–065, существующие игровые исполнители, V2 writer, SIM, каталоги и схема восстановления курса. SHA-256 переданного владельцем проекта совпал с DESIGN — `2e64aef58e321a0703959c32dc66690c26d44d508fd8cc9ee47526183773519f`. Сохранены штатные Player, Party, Skill, ItemHandler и координатор курса. |
| D2 | `AcademyCapabilityCatalogue` экспортирует граф stock. `AcademyScenario066` готовит достижимое состояние, вызывает штатное действие и читает привязанные квитанции `AcademyEffectTrace`. Сцены поддерживают асимметричные партии, PvP, PvE, чемпионов, рейдовые группы и тело эпика. Реализованы источники из книги, формы, экипировки, предмета, кубика, ловушки, питомца и слуги. Получатель, владелец, источник, эпоха, instance, ранг и ordinal сохраняются отдельно. |
| D3 | Динамическая очередь начинает с открытых целей и пополняется по измеренным компонентам. Механика, выбор действия, последовательность и групповое решение получают отдельные гипотезы. FIT, QUAL, BLIND и проверка относительно предыдущего поколения используют независимые блоки. Для сравнения тактик берутся законченные пары. В слепом сравнении базовая политика действует самостоятельно. У кандидата проверяются фактически выбранное действие и квитанция исполнения. |
| D4 | Координатор фиксирует резервирование и единственный результат. Содержимое курса, версия протокола, входы, предыдущее поколение и состояние очереди восстанавливаются с проверкой хешей. Закрытые курсы участвуют в общем индексе по неизменяемой принадлежности. Отдельные Evaluate и Publish проверяют результат и объединяют совместимые вклады. Именованный выпуск хранит список членов и квитанцию публикации. |
| D5 | `AcademyKnowledge` загружается вне тика. Исполнители боевых и партийных действий используют штатное ранжирование, проверяют контекст и нативные ограничения при исполнении. При недостаточном знании выбирается обычный путь. В архив обратной связи попадают только реально принятые `NATIVE_LIVE` записи V2. Их происхождение и наблюдаемые частоты закрепляются в следующем плане, отдельно от контрольных выборок. |
| D6 | Оператор поддерживает Prepare, Plan, Check, StartCourse, Status, Pause, Resume, Stop, Verify, Evaluate, Publish и InspectGeneration. Полный порядок этапов, границы записи и условия отказа описаны в [архитектуре](../academy/ARCHITECTURE.md), [схеме хранения](../academy/DATA_CONTRACT.md) и [руководстве оператора](../academy/OPERATOR.md). |

## Фактическое покрытие

В финальном Check после загрузки приватного мира и stock-книг нативный реестр вернул **65 965 определений рангов и 128 255 привязок компонентов**. Среди них 2 075 получили `NO_MEASURED_HANDLER`. К собственным обработчикам навыка теперь добавлена привязка `EffectPoint`. Она учитывает фактическое изменение угрозы на нативном пути, включая Scorn 503:1–3.

Отдельный структурный экспорт Plan во время реализации учёл 103 профессии и 4 271 допустимую пару профессия/уровень. В нём были 65 957 рангов, 82 372 привязки до добавления intrinsic EffectPoint, 204 набора, 49 питомцев, 111 превращений, 5 014 предметных действий, 466 привязок расходуемых предметов и 1 198 привязок действий питомцев и слуг. Очередь содержала 200 300 открытых гипотез и все 81 сочетание размеров сторон. Эти числа относятся к конкретной выгрузке; финальный Check считал определения непосредственно в своей JVM. Число исполненных рангов за 066 существенно меньше. [Матрица возможностей](../academy/CAPABILITIES.md)

Stock содержит также декларации без подтверждённого пути получения или исполняемого эффекта. Среди них встречаются пустые определения NPC, визуальные команды и предметы, механику которых выполняет обработчик предмета. По 2 075 привязкам без измеряемого обработчика персональное заключение о каждой способности в 066 не делалось. Из 19 ссылок без точного определения штатный lookup у 17 возвращает ранг 1. Два пользовательских навыка остаются выключенными настройкой custom. Сертификация подклассов требует истории квеста и конкретного предмета, а получение кланового навыка требует штатной транзакции клана. Эпический сценарий реализует локальное тело монстра и его доступные нативные механики. Глобальные скрипты допуска, таймеры, награды и персистентные изменения мира в этот режим не входят. Олимпиада отложена владельцем.

Для каждого количественного переноса модель сохраняет связь между исходным и целевым признаком только после самостоятельных QUAL и BLIND целевой группы. Оценки вероятностей попадания, критического удара после попадания и сопротивления используют полностью разрешённые нативные испытания. Поздние изменения переноса, бинарных оценок и привязки Scorn вошли в финальную сборку. Отдельная проверка их качества и индивидуальных ветвей сохраняется для функциональной приёмки.

## Короткие функциональные проверки

| Gate | Наблюдение |
|---|---|
| K0 | Проверены исходные HEAD/remote, ancestry, имеющиеся изменения пользователя и границы Ant055. Работа выполнена в существующей ветке. |
| K1 | Структурный проверяющий проходит по объектам SkillData, сравнивает точные ранги, порядок эффектов и происхождение. Количество строк в графе не используется как свидетельство исполнения. |
| K2 | В частной сцене наблюдались оплаченный Heal, урон Wind Strike, установка Might, снятие и возврат пассива и оружия, воскрешение союзника. Dryad Root дал статус, Cure Poison снял конкретный skill 1168. Hatchling Bright Heal дал собственный дебит MP и рост HP при отдельном владельце. Проверены неравная Party, чемпион, рейдовый лидер и четыре штатных миньона. Fire Trap породила зарегистрированный объект и урон от дочернего 5267:1. Предмет 1060 уменьшился на единицу, после чего наблюдался тик лечения. |
| K3 | Один нативный каст 1011:3 дошёл до сохранённого результата, холодного replay и первого независимого блока FIT. После него QUAL имеет ноль блоков. Синтетические проверочные данные отдельно покрывают переходы политики, компонентов и очереди. |
| K4 | В частном каталоге проверены повторная запись, коллизия, конкурентный writer, повреждение, совместимое наследование FIT, указатели stage/last-good и восстановление выбранного предыдущего поколения. Исходный архив 064 `74fb47192ba5c5bba58daba61bdba3866e832a74b4c4a8668c3a9bc83b8b6939.academy` сохранил свой SHA-256. В нём три строки, stock соответствует исходной привязке, JAR изменился. InspectGeneration вернул `ACADEMY_SEMANTIC_REVALIDATION_REQUIRED` с ожидаемым кодом 1. |
| K5 | Частный reader принял явный BLIND-fixture и обычный reader отклонил его. Подстановка в общей оценке Wind Strike изменила прогноз 100 → 95 при той же вероятности 0,8. Применение Heal дало 106,266 HP при расходе 14 MP. У Braveheart 440:1 прогноз восстановления собственного CP изменился 1 000 → 950 и решение перестало быть допустимым после заполнения CP. Все значения этой проверки помечены FIXTURE_ONLY. |
| K6 | Сборки JDK 25/Ant выполнены в физическом shadow. Отдельная отрицательная проверка Ant055 завершилась кодом 1 при пересечении output с datapack. Дорогие проверки развёрнутой поставки и длительное обучение остаются отдельными этапами. |
| K7 | Форматы, команды, границы, результаты и сохранность зафиксированы здесь и в поддерживаемых документах Академии. |

## Bartz и сохранность

### Финальный кандидат

В финальном `Prepare -RunRoot <qa066b> -Revision 3ac7b3a40261edc952b72f1bd5bf8c467b636f3f` штатный Ant 1.10.17 на JDK 25.0.4.101 собрал 2 522 исходника GS и 56 исходников trainer. Итог `BUILD SUCCESSFUL`, exit 0. SHA-256 приватного GameServer.jar — `79e334e53624243e6f8ed68f479dfbf39ed85d7b4f3fa7ad6f283f952ec8344d`, PhantomCombatTrainer.jar — `a8683528053344ebb7c07ab4c80e8302fa6c11420fb58f9f0a99029ff2d79976`. Промежуточная сборка `jar combat-trainer compile-tests` завершилась кодом 0, с пятью предупреждениями в прежних тестах.

Согласно уточнённому приоритету владельца на этих финальных JAR выполнен один `Check -RunRoot <qa066b>`. Штатный Heal 1011:3 дал шесть записей, один независимый блок FIT и ноль квалифицированных строк. Контрольная цепочка после холодного открытия — `164dc125e9c46ea19708994e69efd439dc1dbe783ae52c61158eed6def60bc2c`, exit 0. Наблюдения в K2, K4 и K5 получены на промежуточных сборках при реализации. Дополнительно там исполнились обе связанные обычные атаки, однократный расход предмета 3031 при призыве слуги, выбор PvP-поддержки и ограниченная поправка для состава 2×2.

### Завершение процессов и scratch

Управляемый scratch — `D:\Temp\Codex\PhantomWorld\PHANTOM-ACADEMY-COMPLETE-LEARNING-ARCHITECTURE-066\`. До создания второго shadow предыдущий был удалён. Для qa066a очищены 14 675 файлов и 279 154 513 байт, для qa066b — 12 344 файла и 227 747 163 байта. В сумме удалено около 483,4 МиБ. Перед каждым удалением проверены канонический путь, маркер владения, отсутствие reparse points, процессов данного run и открытых файлов на несовместимую запись. Оба каталога отсутствуют. Временные файлы и процессы задачи не оставлены. Резервная копия не создавалась. Долговременные свидетельства — исходники, результаты, размеры и хеши в Git. Блокеров уборки нет.

Mojibake-маркеры в изменённых файлах проверены. Совпадений нет.

Escaped Cyrillic в изменённых файлах проверен отдельным поиском, включая XML numeric references. Совпадений нет.

### Защищённые файлы и процессы

Защищённая поставка 061 имеет идентификатор `f2e8a7c33dff37d7409d8b3e741147d5e7595276`. Проверены до и после работы SHA-256 защищённых файлов.

| Файл | SHA-256 |
|---|---|
| GameServer.jar | `b761592bfea373bbb6a97282a96090fabd52473fb5428487afecbe559fdf48e6` |
| LoginServer.jar | `e30a5cae1536134d5f266fd91cdea1da4bfd9df5002431a16ac0ea9bb9a4b501` |
| BUILD_INFO.json | `334c2ac5bb4b85f72ac4ffafd1c5de823fccf2e282378a8080a99ee8c670aa46` |
| game/java.cfg | `58f43f6edda14e3611ececb2cee59cd665dcc20cd8be0f34b20964c451e17a8b` |

При повторной проверке те же javaw PID 25544 и 34224 и mariadbd PID 19068 имели прежнее время запуска. GS, LS и SQL продолжили работу. Для проверки этого факта использовались файловые хеши и список процессов Windows. Конфигурация Bartz с выключенной Академией, старые V1/V2/SIM, learned и handoffs сохранены. Обращений к MAIN3308, операций SQL, Attach, HotSwap, Computer Use и force-kill не выполнялось.

## Git и область поставки

Изменения реализации закреплены в `3ac7b3a40261edc952b72f1bd5bf8c467b636f3f`. Владелец разрешил обычные commit/push в feature/phantom-world и независимую сверку origin. При инспекции использованы `git symbolic-ref --short HEAD`, `git rev-parse HEAD`, `git status --short --branch`, `git status --porcelain=v1 -- <пути>`, `git diff -- <пути>`, `git fetch origin feature/phantom-world`, `git ls-remote --exit-code origin refs/heads/feature/phantom-world` и `git merge-base --is-ancestor c9cd4a040cc03d811d9e2838694b0c5c7ff81b95 HEAD`. Prepare читает выбранный commit командами `git -C $repo rev-parse --verify`, `git -C $repo ls-tree` и `git -C $repo archive --format=tar` с ограниченным набором путей stock/сборки.

Коммит исходников использовал `git -c core.safecrlf=false add -- @f`, `git -c core.whitespace=cr-at-eol diff --cached --check -- @f` и `git -c core.safecrlf=false commit --only -m 'Implement native combat Academy architecture 066' -- @f`. Перед индексацией выполнен также `git -c core.whitespace=cr-at-eol diff --check -- @f`. Режим cr-at-eol соответствует сохранённым в исходном дереве Windows-окончаниям строк. Все 81 пути `@f` приведены ниже относительно модуля High Five. Вторая запись включает только четыре документа в `docs/phantoms/academy/` и настоящий отчёт.

<details>
<summary>Точный состав исходников и оператора</summary>

| Каталог | Файлы |
|---|---|
| `java/org/l2jmobius/gameserver/data/xml` | `PetDataTable.java`, `PetSkillData.java`, `SkillData.java` |
| `java/org/l2jmobius/gameserver/model/actor` | `AcademyEffectTrace.java`, `AcademyImpact.java`, `Creature.java`, `Player.java`, `PlayerNativeEvidence.java` |
| `java/org/l2jmobius/gameserver/model/actor/holders/creature` | `EffectList.java` |
| `java/org/l2jmobius/gameserver/model/actor/holders/npc` | `AggroInfo.java` |
| `java/org/l2jmobius/gameserver/model/actor/instance` | `BabyPet.java`, `Cubic.java`, `GrandBoss.java`, `Pet.java`, `RaidBoss.java`, `Trap.java` |
| `java/org/l2jmobius/gameserver/model/actor/status` | `CreatureStatus.java`, `PlayerStatus.java` |
| `java/org/l2jmobius/gameserver/model/actor/tasks/npc/trap` | `TrapTriggerTask.java` |
| `java/org/l2jmobius/gameserver/model/actor/transform` | `Transform.java` |
| `java/org/l2jmobius/gameserver/model/effects` | `AbstractEffect.java` |
| `java/org/l2jmobius/gameserver/model/events/listeners` | `ConsumerEventListener.java` |
| `java/org/l2jmobius/gameserver/model/item` | `ItemTemplate.java`, `Weapon.java` |
| `java/org/l2jmobius/gameserver/model/skill` | `BuffFinishTask.java`, `BuffInfo.java`, `Skill.java` |
| `java/org/l2jmobius/gameserver/model/stats/functions` | `FuncTemplate.java` |
| `java/org/l2jmobius/gameserver/network/clientpackets` | `RequestAcquireSkill.java`, `RequestExEnchantSkill.java`, `UseItem.java` |
| `java/org/l2jmobius/gameserver/network/serverpackets` | `Die.java` |
| `java/org/l2jmobius/gameserver/phantoms/combat` | `AcademyFollowup.java`, `AcademyKnowledge.java`, `AcademyLiveFeedback.java`, `AcademyMechanics.java`, `AcademyTactics.java`, `L2jCombatBackend.java`, `PhantomAreaControl131.java`, `PhantomCombatExperience.java`, `PhantomCombatKnowledgeShadow.java`, `PhantomNativeCombatCapability.java`, `PhantomSupportEffectAuthority.java`, `PhantomTacticalCombat.java`, `PhantomTacticalDecision.java` |
| `java/org/l2jmobius/gameserver/phantoms/party` | `L2jPhantomPartyBackend.java`, `PhantomPartyBackend.java`, `PhantomPartyTactics.java` |
| `test/java/org/l2jmobius/gameserver/phantoms/combat` | `AcademyCampaignChecks.java` |
| `tools/phantom-runtime` | `Invoke-CombatAcademy062.ps1` |
| `tools/phantom-runtime/combat-training/org/l2jmobius/gameserver/phantoms/combat` | `AcademyAdaptiveChecks.java`, `AcademyAdaptivePlanner.java`, `AcademyCampaign.java`, `AcademyCampaignLearning.java`, `AcademyCampaignPlan.java`, `AcademyCampaignWorker.java`, `AcademyCapabilityCatalogue.java`, `AcademyCourseStorage.java`, `AcademyCurriculumObjectives.java`, `AcademyFitHistory.java`, `AcademyFunctionalReplay.java`, `AcademyGenerationInspection.java`, `AcademyLivePrior.java`, `AcademyNativeEpisode.java`, `AcademyNativeTransferCheck.java`, `AcademyObjectivePlan.java`, `AcademyRepository.java`, `AcademyRepositoryChecks.java`, `AcademyScenario066.java`, `AcademyScenario066Checks.java`, `AcademySkillCurriculum.java`, `AcademySkillCurriculumChecks.java`, `AcademyTransfer066.java` |
| `tools/phantom-runtime/combat-training/org/l2jmobius/gameserver/phantoms/player` | `AcademyAcquisition066.java`, `AcademyActions.java`, `AcademyActors.java`, `AcademyConsumables066.java`, `AcademyEquipment066.java`, `AcademyEquipment066Checks.java`, `AcademyLinked066.java`, `AcademyRaidRoster.java` |

</details>

Для поставки использован `git push origin HEAD:refs/heads/feature/phantom-world`. После push реализации отдельный `git ls-remote --exit-code origin refs/heads/feature/phantom-world` вернул `3ac7b3a40261edc952b72f1bd5bf8c467b636f3f`. Для документов используются `git add -- @docs`, `git -c core.whitespace=cr-at-eol diff --cached --check -- @docs` и `git commit --only -m 'Document Academy 066 implementation and functional handoff' -- @docs`, затем обычный push и независимый ls-remote. Итоговый SHA коммита с этим отчётом передаётся владельцу после публикации.
