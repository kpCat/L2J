package org.l2jmobius.gameserver.phantoms.player;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.config.IdManagerConfig;
import org.l2jmobius.gameserver.config.NpcConfig;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.RatesConfig;
import org.l2jmobius.gameserver.config.custom.ClassBalanceConfig;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.handler.ItemHandler;
import org.l2jmobius.gameserver.model.World;
import org.l2jmobius.gameserver.model.actor.Creature;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerLinkedAttackEvidence.Receipt;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.Summon;
import org.l2jmobius.gameserver.model.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.instance.Pet;
import org.l2jmobius.gameserver.model.actor.instance.Servitor;
import org.l2jmobius.gameserver.model.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.model.item.holders.ItemHolder;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.item.type.WeaponType;
import org.l2jmobius.gameserver.model.skill.enums.SkillFinishType;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatContextCatalog;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatExperience;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.ActionKind;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Source;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Subject;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledgeStore;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLegacyKnowledge;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLinked042Checks;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLinkedScenarios;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLinkedScenarios.Proposal;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLinkedScenarios.Role;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLinkedTraining;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatRuntime043Checks;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.Ability;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.Actor;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatSharedTraining;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatStockLoadout;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign;
import org.l2jmobius.gameserver.phantoms.combat.PhantomNativeCombatCapability;
import org.l2jmobius.gameserver.phantoms.player.PhantomPickup109Checks.Managed;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SkillRef;

/** Real stock objects with a private inventory, World and native work only in the forked DB-free JVM. */
final class PhantomLinked042Fixture
{
	private static final int X = 7050, Y = 3711;
	private static final long PROFILE = 42042;
	private static final long TIME = 1_800_000_000_000L;

	private record Selected(Actor owner, Proposal proposal) { }
	private record Equipped(Item control, int item, int count) { }

	static void run(Path root, String mode) throws Exception
	{
		final Path datapack = Path.of(".").toRealPath();
		check(root.isAbsolute() && root.equals(root.toRealPath()) && datapack.startsWith(root)
			&& Files.isRegularFile(root.resolve(".codex-owned.json")) && !DatabaseFactory.isInitialized(), "Expected owned DB-free scratch");
		PlayerConfig.load();
		NpcConfig.load();
		RatesConfig.load();
		ClassBalanceConfig.load();
		IdManagerConfig.load();
		IdManagerConfig.DATABASE_CLEAN_UP = false;
		final boolean runtime = "native043-linked".equals(mode);
		final boolean nativeRun = runtime || "native042".equals(mode);
		PhantomPickup109Checks.loadRecallDatapack(root.resolve(nativeRun ? "geo" : "no-model-geodata"));
		final var catalog = PhantomCombatContextCatalog.load(datapack);
		final var generator = new PhantomCombatScenarioGenerator(catalog);
		final var stock = PhantomCombatLinked042Checks.stock(datapack, generator);
		final var selections = select(generator, stock);
		if (nativeRun) { nativeRun(root, datapack, catalog, selections, runtime); }
		else { campaigns(root, datapack, stock, selections, mode.endsWith("-replay")); }
		check(!DatabaseFactory.isInitialized(), "042 initialized JDBC");
	}

	private static List<Selected> select(PhantomCombatScenarioGenerator generator, PhantomCombatLinkedScenarios stock)
	{
		final var servitors = new ArrayList<Selected>();
		Selected direct = null;
		Selected pet = null;
		for (int i = 0; i < generator.bandCount(); i++)
		{
			final var actor = generator.actorAt(42042, i);
			if (actor.level() < 20 || actor.level() > 56) { continue; }
			final var options = stock.options(actor);
			final var linked = options.stream().filter(p -> p.role() == Role.SERVITOR).toList();
			for (var proposal : linked)
			{
				final var activation = SkillData.getInstance().getSkill(proposal.rank().skillId(), proposal.rank().skillLevel());
				if (proposal.summon().summonItemId() > 0 && activation.getHitTime() <= 6000)
				{
					final var selection = new Selected(actor, proposal);
					servitors.add(selection);
					if (direct == null && proposal.commandSkills().stream().anyMatch(skill -> PhantomNativeCombatCapability.mechanics(skill) != null)) { direct = selection; }
				}
			}
			if (pet == null && linked.isEmpty())
			{
				final var candidate = options.stream().filter(p -> p.role() == Role.COMBAT_PET && p.level() <= actor.level()
					&& p.pet().foodItemIds().stream().min(Integer::compare).map(id -> ItemData.getInstance().getTemplate(id) instanceof EtcItem food
						&& "PetFood".equals(food.getHandlerName())).orElse(false)).findFirst();
				if (candidate.isPresent()) { pet = new Selected(actor, candidate.get()); }
			}
		}
		check(direct != null && pet != null, "Stock selection lacks a direct servitor or combat pet");
		final var first = direct;
		final var firstRace = PlayerClass.getPlayerClass(first.owner().classId()).getRace();
		final var second = servitors.stream().filter(s -> PlayerClass.getPlayerClass(s.owner().classId()).getRace() != firstRace
			&& s.owner().band() != first.owner().band() && !s.proposal().rank().equals(first.proposal().rank())).findFirst().orElseThrow();
		for (var s : List.of(first, second, pet))
		{ System.out.printf("LINKED042_SELECTED owner=%d/%d band=%d linked=%s/%d/%d rank=%s%n", s.owner().classId(), s.owner().level(),
			s.owner().band(), s.proposal().role(), s.proposal().npc(), s.proposal().level(), s.proposal().rank()); }
		return List.of(first, second, pet);
	}

	private static Equipped equip(Player owner, Selected selected, boolean paid) throws Exception
	{
		PhantomPickup109Checks.setupStockActor(owner, selected.owner().level());
		SkillTreeData.getInstance().getAllAvailableSkills(owner, owner.getPlayerClass(), false, true, false).stream()
			.filter(skill -> skill.isPassive()).forEach(skill -> owner.addSkill(skill, false));
		final var weapon = PhantomCombatStockLoadout.variants(owner.getExpertiseLevel()).stream()
			.filter(v -> v.grade().getLevel() == 0 && v.family() == WeaponType.SWORD && v.modeled()).findFirst().orElseThrow();
		owner.getInventory().equipItem(item(owner, weapon.itemId(), 1));
		owner.refreshExpertisePenalty();
		owner.setCurrentHpMp(owner.getMaxHp(), owner.getMaxMp());
		final var proposal = selected.proposal();
		if (proposal.fromControlItem()) { return new Equipped(item(owner, proposal.pet().controlItemId(), 1), 0, 0); }
		final var activation = SkillData.getInstance().getSkill(proposal.rank().skillId(), proposal.rank().skillLevel());
		owner.addSkill(activation, false);
		if (paid) { item(owner, activation.getItemConsumeId(), 2 * activation.getItemConsumeCount()); }
		return new Equipped(null, activation.getItemConsumeId(), activation.getItemConsumeCount());
	}

	private static Item item(Player owner, int id, int count)
	{
		final var item = new Item(id) { @Override public void updateDatabase(boolean force) { } };
		item.setCount(count);
		check(owner.getInventory().addItem(ItemProcessType.REWARD, item, owner, null) == item, "Fixture item insertion failed");
		return item;
	}

	private static Item food(Pet pet, Proposal proposal)
	{
		final int id = proposal.pet().foodItemIds().stream().min(Integer::compare).orElseThrow();
		final var food = new Item(id) { @Override public void updateDatabase(boolean force) { } };
		food.setCount(4);
		check(pet.getInventory().addItem(ItemProcessType.REWARD, food, pet.getOwner(), null) == food, "Fixture pet food insertion failed");
		return food;
	}

	private static NpcTemplate target(Selected selected, int offset)
	{
		final int low = Math.max(1, Math.min(selected.owner().level(), selected.proposal().level()) - 6);
		return NpcData.getInstance().getTemplates(t -> t.isType("Monster") && t.isTargetable() && !t.isUndying() && !t.isQuestMonster()
			&& t.getExp() > 0 && t.getLevel() >= low && t.getLevel() <= low + 5 && t.getBaseHpMax() >= 100 && t.getBaseHpMax() <= 2500).stream()
			.sorted(Comparator.comparingDouble(NpcTemplate::getBaseHpMax).reversed().thenComparingInt(NpcTemplate::getId)).skip(offset).findFirst().orElseThrow();
	}

	private static Summon stockBody(Player owner, Proposal proposal, Equipped equipped, boolean paid)
	{
		final var template = NpcData.getInstance().getTemplate(proposal.npc());
		if (equipped.control() != null)
		{
			final var pet = new Pet(template, owner, equipped.control(), (byte) proposal.level());
			pet.setCurrentFed(Math.max(1, (int) (pet.getMaxFed() * proposal.pet().hungryLimit() / 100f)));
			if (paid) { food(pet, proposal); }
			return pet;
		}
		final var summon = new Servitor(template, owner);
		final var fact = proposal.summon();
		summon.setReferenceSkill(owner.getKnownSkill(fact.skillId()));
		summon.setExpMultiplier((float) fact.expMultiplier());
		summon.setLifeTime(fact.lifetimeMillis());
		summon.setItemConsume(new ItemHolder(fact.upkeepItemId(), fact.upkeepItemCount()));
		summon.setItemConsumeInterval(fact.upkeepIntervalMillis());
		return summon;
	}

	private static PhantomCombatLinkedTraining.Fixture capture(PhantomCombatLinkedScenarios stock, Selected selected, boolean paid, int offset) throws Exception
	{
		return capture(stock, selected, paid, offset, false);
	}

	private static PhantomCombatLinkedTraining.Fixture capture(PhantomCombatLinkedScenarios stock, Selected selected, boolean paid, int offset, boolean buffed) throws Exception
	{
		final var target = new Monster(target(selected, offset));
		try (var managed = new Managed(PlayerClass.getPlayerClass(selected.owner().classId()), PROFILE);
			var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final var owner = managed.player;
			final var equipped = equip(owner, selected, paid);
			owner.setXYZ(X, Y, -2640);
			target.setXYZ(X + 8, Y, -2640);
			target.setCurrentHpMp(target.getMaxHp(), target.getMaxMp());
			SkillRef buff = null;
			if (buffed)
			{
				final var skill = selected.owner().candidates().stream().filter(candidate -> candidate.ability() == Ability.SELF_OR_ALLY_BUFF)
					.map(candidate -> SkillData.getInstance().getSkill(candidate.rank().skillId(), candidate.rank().skillLevel()))
					.filter(s -> !s.hasNegativeEffect() && !s.hasCastPreconditions() && !s.hasItemCastPreconditions()
						&& s.checkCondition(owner, owner, false) && s.checkCondition(owner, owner, true)).findFirst().orElseThrow();
				owner.addSkill(skill, false);
				PlayerNativeWork.run(owner, "capture042-buff", () -> skill.applyEffects(owner, owner));
				buff = new SkillRef(skill.getId(), skill.getLevel());
			}
			final var prep = PhantomCombatLinkedTraining.prepare(stock, owner, target, selected.proposal(), buff);
			final var link = stockBody(owner, selected.proposal(), equipped, paid);
			try
			{
				link.setXYZ(X, Y, -2640);
				link.fullRestore();
				if (!paid && link instanceof Pet pet) { pet.setCurrentFed(Math.min(pet.getPetLevelData().getPetFeedBattle(), pet.getPetLevelData().getPetFeedNormal())); }
				try { PhantomCombatLinkedTraining.capture(prep, link); throw new AssertionError("Foreign or detached body accepted"); }
				catch (IllegalArgumentException expected) { check("LINKED_STOCK_CAPTURE_REFUSED".equals(expected.getMessage()), expected.toString()); }
				owner.setPet(link);
				return PhantomCombatLinkedTraining.capture(prep, link);
			}
			finally { owner.setPet(null); link.deleteMe(); }
		}
		finally { target.deleteMe(); }
	}

	private static void campaigns(Path root, Path datapack, PhantomCombatLinkedScenarios stock, List<Selected> selections, boolean replay) throws Exception
	{
		final var a = new ArrayList<PhantomCombatLinkedTraining.Fixture>();
		for (var selected : selections) { a.add(capture(stock, selected, true, 0)); }
		final var b = new ArrayList<>(a);
		b.add(capture(stock, selections.getLast(), true, 1));
		final var unpaid = capture(stock, selections.getFirst(), false, 0);
		final var refused = PhantomCombatLinkedTraining.compare(unpaid, 42).coupled();
		check(refused.linkedEnd() == PhantomCombatLinkedTraining.End.ACTIVATION_REFUSED && refused.linkedActions() == 0
			&& refused.activationItems() == 0, "Unpaid summon attacked");
		final var starving = PhantomCombatLinkedTraining.compare(capture(stock, selections.getLast(), false, 0), 31).coupled();
		check(starving.linkedEnd() == PhantomCombatLinkedTraining.End.STARVING && starving.food() == 0 && starving.linkedHp() == 0
			&& starving.linkedStoppedAt() > 0 && starving.lastLinkedIssue() < starving.linkedStoppedAt() && starving.lastLinkedImpact() < starving.linkedStoppedAt(),
			"No terminal pet starvation on a depleted feed bar: " + brief(starving));
		final var buffed = capture(stock, selections.getFirst(), true, 0, true);
		final var buffResult = PhantomCombatLinkedTraining.compare(buffed, 31).coupled();
		check(buffResult.observations().stream().anyMatch(o -> Subject.of(o.context()) == Subject.OWNER && o.context().effects().traits() != 1)
			&& !buffed.fingerprint().equals(a.getFirst().fingerprint()), "Native owner buff missing from model context");
		System.out.printf("LINKED042_MODEL_CONTROLS noActivation=%s starvation=%s ownerBuff=true xpStock=%s%n",
			refused.linkedEnd(), brief(starving), a.stream().map(PhantomCombatLinkedTraining.Fixture::stockExperience).toList());
		boolean linkedSkill = false, fed = false;
		for (var fixture : b)
		{
			PhantomCombatLinkedTraining.Pair positive = null;
			PhantomCombatLinkedTraining.Result last = null;
			for (int i = 0; i < 32; i++)
			{
				final var pair = PhantomCombatLinkedTraining.compare(fixture, i);
				final var coupled = pair.coupled();
				last = coupled;
				check(coupled.targetHp() >= 0 && pair.ownerOnly().linkedDamage() == 0 && pair.ownerOnly().linkedActions() == 0, "Paired damage partition broke");
				if (coupled.linkedDamage() > 0) { positive = pair; }
				linkedSkill |= coupled.observations().stream().anyMatch(o -> Subject.of(o.context()) == Subject.SERVITOR && o.skill().id() != 0);
				fed |= coupled.food() > 0;
			}
			check(positive != null, "No applied linked damage for " + fixture.proposal().rank() + ": " + brief(last));
			System.out.printf(Locale.ROOT, "LINKED042_PAIR kind=%s npc=%d level=%d rank=%s skill=%s baseline=%s coupled=%s%n", fixture.proposal().role(),
				fixture.proposal().npc(), fixture.proposal().level(), fixture.proposal().rank(), fixture.linkedSkill(), brief(positive.ownerOnly()), brief(positive.coupled()));
		}
		check(linkedSkill && fed, "Missing supported linked skill or paid pet feed");
		final var campaignA = new PhantomCombatTrainingCampaign(stock, a, 42042, TIME);
		final var campaignB = new PhantomCombatTrainingCampaign(stock, b, 42043, TIME + 1000);
		final var shared = PhantomCombatSharedTraining.linked(root.resolve("shared042"), datapack, stock);
		final Path isolated = root.resolve("isolated042");
		if (replay)
		{
			final var ar = shared.importIsolated(campaignA, isolated);
			final var br = shared.run(campaignB, 288);
			check(ar.newlyAccepted() == 0 && br.newlyAccepted() == 0 && ar.campaignReceipts() > 0 && br.campaignReceipts() > 0, "Cold receipt replay changed");
			System.out.printf("LINKED042_PROCESS_REPLAY A=%d/%d B=%d/%d%n", ar.trials(), ar.campaignReceipts(), br.trials(), br.campaignReceipts());
			return;
		}
		campaignA.run(isolated, datapack, 256);
		final var imported = shared.importIsolated(campaignA, isolated);
		check(imported.trials() == 256 && imported.newlyAccepted() > 0 && shared.importIsolated(campaignA, isolated).newlyAccepted() == 0,
			"Exact import or dedup failed");
		final var second = shared.run(campaignB, 256);
		check(second.before().stream().anyMatch(x -> x.coverage() > 0) && second.after().stream().allMatch(x -> x.coverage() > 0)
			&& second.visits().stream().noneMatch(v -> v == 0), "Campaign coverage or transfer failed");
		shared.compact();
		final var cold = PhantomCombatSharedTraining.linked(root.resolve("shared042"), datapack, stock);
		final var resumed = cold.run(campaignB, 288);
		check(resumed.trials() == 288 && resumed.newlyAccepted() > 0, "Cold resume failed");
		System.out.printf("LINKED042_CAMPAIGNS A=%d/%d B=%d/%d resumed=%d/+%d coverage=%s size=%s pairsPerSecond=%.1f%n",
			imported.trials(), imported.campaignReceipts(), second.trials(), second.campaignReceipts(), resumed.trials(), resumed.newlyAccepted(),
			second.visits(), resumed.store(), 512e9 / (imported.elapsedNanos() + second.elapsedNanos()));
	}

	private static String brief(PhantomCombatLinkedTraining.Result result)
	{
		return "outcome=" + result.outcome() + " ms=" + result.millis() + " HP/MP=" + result.ownerHp() + "/" + result.ownerMp()
			+ " linked=" + result.linkedHp() + "/" + result.linkedMp() + " dealt=" + result.ownerDamage() + "/" + result.linkedDamage()
			+ " items=" + result.activationItems() + "/" + result.upkeepItems() + "/" + result.food() + " end=" + result.linkedEnd()
			+ " stop/lastIssue/lastImpact=" + result.linkedStoppedAt() + "/" + result.lastLinkedIssue() + "/" + result.lastLinkedImpact();
	}

	private static void nativeRun(Path root, Path datapack, PhantomCombatContextCatalog catalog, List<Selected> selections, boolean runtime) throws Exception
	{
		final Path shadow = runtime ? PhantomBasicAttackNative041Checks.runtimeDirectory(datapack) : root.resolve("native042-v2");
		final Path current = PhantomBasicAttackNative041Checks.currentCheckpoint(datapack);
		final var baseline = runtime ? PhantomBasicAttackNative041Checks.gitBaseline(root) : null;
		final var firstBoot = runtime ? PhantomBasicAttackNative041Checks.readStatus(shadow, "CLOSED", 5, 3, 2, 3) : null;
		final var grownV1 = runtime ? PhantomCombatLegacyKnowledge.read(current) : null;
		if (runtime)
		{
			check(grownV1.revision() == baseline.revision() + 1 && !grownV1.sha256().equals(baseline.sha256()), "043 requires the grown V1 from the first JVM");
			firstBoot.checkPin(baseline, grownV1.revision(), catalog.fingerprint());
			PhantomBasicAttackNative041Checks.verifyArchive(shadow, PhantomBasicAttackNative041Checks.gitCheckpoint(root), baseline);
		}
		else
		{
			check(!Files.exists(shadow) && !Files.exists(current), "Use fresh isolated native state");
			System.setProperty("phantom.combat.knowledgeV2.shadow", "true");
			System.setProperty("phantom.combat.knowledgeV2.directory", shadow.toString());
			System.setProperty("phantom.combat.knowledgeV2.linkedAttacks", "true");
		}
		PhantomCombatExperience.start(datapack);
		final var receipts = new ArrayList<Receipt>();
		final long carried = runtime ? 3 : 0;
		try
		{
			check(PhantomCombatExperience.observesLinkedAttacks(), "Opt-in not enabled");
			if (runtime)
			{
				final var active = PhantomBasicAttackNative041Checks.readStatus(shadow, "ACTIVE", 0, 0, 0, carried);
				active.checkPin(baseline, grownV1.revision(), catalog.fingerprint());
				active.checkContinuity(firstBoot, true);
			}
			for (var selected : selections) { nativeFight(selected, receipts, receipts.isEmpty()); }
			check(PhantomCombatExperience.observeLinkedAttack(receipts.getFirst()), "Could not resubmit the exact captured native receipt");
			if (runtime)
			{
				PhantomCombatRuntime043Checks.checkpoint();
				final var active = PhantomBasicAttackNative041Checks.readStatus(shadow, "ACTIVE", 6, 5, 1, carried + 5);
				active.checkPin(baseline, grownV1.revision(), catalog.fingerprint());
				active.checkKinds("owner", 1, 1);
				active.checkKinds("servitor", 4, 3);
				active.checkKinds("pet", 1, 1);
			}
		}
		finally { PhantomCombatExperience.stop(); }
		if (runtime)
		{
			final var closed = PhantomBasicAttackNative041Checks.readStatus(shadow, "CLOSED", 6, 5, 1, carried + 5);
			closed.checkPin(baseline, grownV1.revision(), catalog.fingerprint());
			closed.checkContinuity(firstBoot, true);
			check(PhantomCombatLegacyKnowledge.read(current).equals(grownV1), "Linked shadow changed independent V1");
			PhantomBasicAttackNative041Checks.verifyArchive(shadow, PhantomBasicAttackNative041Checks.gitCheckpoint(root), baseline);
		}
		try (var store = new PhantomCombatKnowledgeStore(shadow, catalog.fingerprint()))
		{
			check(store.fault() == null && receipts.size() == 5 && store.receiptCount() == carried + 5 && Objects.equals(store.legacy(), baseline),
				"Unexpected native action attribution: " + store.receiptCount());
			for (var receipt : receipts)
			{
				final var action = receipt.action();
				final long now = System.currentTimeMillis();
				final var nativeForecast = store.forecast(Source.NATIVE, PROFILE, action.action(), action.context(), action.expected(), now);
				check(nativeForecast.personalEpisodes() == 1 && Math.abs(nativeForecast.meanObserved() - receipt.hp()) < 0.01
					&& store.forecast(Source.SIMULATED, PROFILE, action.action(), action.context(), action.expected(), now).episodes() == 0
					&& store.nativeLinkedProvenance(action.episode(), action.action()).orElseThrow().equals(action.provenance()),
					"Cold linked receipt differs from native HP write");
				System.out.printf(Locale.ROOT, "LINKED042_NATIVE role=%s action=%s identity=%s hp=%.3f%n", Subject.of(action.context()), action.action(), action.identity(), receipt.hp());
			}
			if (runtime)
			{
				System.out.println("COMBAT043_NATIVE_COLD_PASS carried=3 linked=5 receipts=8 replayDuplicates=1 stockSummonScript=true JDBC=false");
				return;
			}
			store.compact();
		}
		try (var store = new PhantomCombatKnowledgeStore(shadow, catalog.fingerprint()))
		{
			check(store.receiptCount() == 5, "Native compacted replay lost receipts");
			for (var receipt : receipts)
			{
				final var action = receipt.action();
				check(store.nativeLinkedProvenance(action.episode(), action.action()).orElseThrow().equals(action.provenance()), "Native compacted replay lost exact issuance fields");
			}
			System.out.println("LINKED042_NATIVE_COLD receipts=5 exactMetadata=5 compactedMetadata=5 duplicateAccepted=0");
		}
	}

	private static void nativeFight(Selected selected, List<Receipt> receipts, boolean ownerAlso) throws Exception
	{
		final var geo = GeoEngine.getInstance();
		check(geo.hasGeo(X, Y), "Native fixture needs exact geodata tile 20_18");
		final int z = geo.getHeight(X, Y, -2640);
		final var target = new Monster(target(selected, 0));
		try (var managed = new Managed(PlayerClass.getPlayerClass(selected.owner().classId()), PROFILE);
			var outbound = managed.player.attachOutboundSession(new HeadlessPlayerOutboundSession(32, 512)))
		{
			final var owner = managed.player;
			final var equipped = equip(owner, selected, true);
			owner.setOnlineStatus(true, false);
			owner.spawnMe(X, Y, z);
			target.setCurrentHpMp(target.getMaxHp(), target.getMaxMp());
			target.disableCoreAI(true);
			target.spawnMe(X + 8, Y, z);
			check(target.getObjectId() > 0 && target.getNativeEvidenceTarget().spawnGeneration() > 0, "Invalid stock recipient identity");
			try
			{
				final Summon link;
				if (equipped.control() == null)
				{
					final var skill = owner.getKnownSkill(selected.proposal().rank().skillId());
					final long before = owner.getInventory().getInventoryItemCount(equipped.item(), -1);
					owner.setTarget(owner);
					PlayerNativeWork.run(owner, "native042-summon", () -> check(owner.useMagic(skill, false, true), "Native summoning cast refused"));
					await(() -> owner.getSummon() instanceof Servitor && owner.getSummon().isSpawned(),
					"native servitor activation rank=" + skill.getId() + ":" + skill.getLevel() + " castMillis=" + owner.calculateSkillCastTime(skill));
					link = owner.getSummon();
					final var servitor = (Servitor) link;
					check(servitor.getReferenceSkill() == skill.getId() && servitor.getReferenceSkillRank() == skill.getLevel(),
						"Compiled stock Summon.java did not bind the exact reference Skill overload");
					check(owner.getInventory().getInventoryItemCount(equipped.item(), -1) == before - equipped.count(), "Native summon cost not paid");
					System.out.printf("LINKED042_NATIVE_ACTIVATE class=%d level=%d npc=%d item=%d paid=%d%n", owner.getActiveClass(), owner.getLevel(), link.getId(), equipped.item(), equipped.count());
				}
				else
				{
					final var pet = (Pet) stockBody(owner, selected.proposal(), equipped, false);
					owner.setPet(pet);
					World.getInstance().addPet(owner.getObjectId(), pet);
					pet.fullRestore();
					pet.spawnMe(X, Y, z);
					final var food = food(pet, selected.proposal());
					final int fed = pet.getCurrentFed();
					check(ItemHandler.getInstance().getHandler(food.getEtcItem()).onItemUse(pet, food, false)
						&& food.getCount() == 3 && pet.getCurrentFed() > fed, "Native pet feed had no paid result");
					System.out.printf("LINKED042_NATIVE_FEED class=%d level=%d pet=%d level=%d control=%d food=%d/1 fed=%d/%d%n",
						owner.getActiveClass(), owner.getLevel(), pet.getId(), pet.getLevel(), equipped.control().getId(), food.getId(), fed, pet.getCurrentFed());
					link = pet;
				}
				link.setFollowStatus(false);
				link.setXYZ(X, Y, z);
				owner.setTarget(target);
				link.setTarget(target);
				receipts.add(land(owner, managed, link, target));
				if (ownerAlso)
				{
					receipts.add(land(owner, managed, owner, target));
					negativeSwings(owner, managed, link, target);
					receipts.add(nativeDirect(owner, managed, link, target, selected.proposal()));
				}
				check(managed.scope.firstNativeIncident() == null, "Native owned work failed");
			}
			finally
			{
				final var link = owner.getSummon();
				if (link != null)
				{
					link.getAI().setIntention(Intention.IDLE);
					link.abortAttack();
					if (link instanceof Pet pet) { pet.stopFeed(); World.getInstance().removePet(owner.getObjectId()); }
					link.decayMe();
					owner.setPet(null);
				}
				owner.getAI().setIntention(Intention.IDLE);
				owner.abortAttack();
				owner.abortCast();
				owner.setOnlineStatus(false, false);
				if (owner.isSpawned()) { owner.decayMe(); }
			}
		}
		finally { target.deleteMe(); }
	}

	private static Receipt nativeDirect(Player owner, Managed managed, Summon link, Monster target, Proposal proposal) throws Exception
	{
		final var skill = proposal.commandSkills().stream().filter(s -> PhantomNativeCombatCapability.mechanics(s) != null).findFirst().orElseThrow();
		await(() -> !link.isAttackDisabled() && !link.isCastingNow(), "native linked skill readiness");
		target.setCurrentHp(target.getMaxHp());
		final double mp = link.getCurrentMp();
		final var prior = managed.scope.evidence().lastLinkedAttack();
		PlayerNativeWork.run(owner, "native042-linked-command", () -> check(link.useMagic(skill, false, true), "Stock linked cast refused"));
		await(() -> managed.scope.evidence().lastLinkedAttack() != prior, "linked skill HP receipt");
		final var receipt = managed.scope.evidence().lastLinkedAttack();
		check(receipt.action().action().kind() == ActionKind.SKILL && receipt.action().action().id() == skill.getId()
			&& receipt.action().action().rank() == skill.getLevel() && link.getCurrentMp() < mp, "Linked skill lost its rank or native MP debit");
		return receipt;
	}

	private static void negativeSwings(Player owner, Managed managed, Summon link, Monster target) throws Exception
	{
		check(refusedSwing(owner, managed, link, target, () -> { owner.setPet(null); owner.setPet(link); }, () -> { }, true), "Stale assignment did not reach HP writer");
		owner.setPet(null);
		try { check(refusedSwing(owner, managed, link, target, () -> { }, () -> { }, true), "Detached actor did not reach HP writer"); }
		finally { owner.setPet(link); }
		check(refusedSwing(owner, managed, link, target, () -> { target.setDead(true); target.setDead(false); }, () -> { }, true),
			"Stale target life did not reach HP writer");
		check(!refusedSwing(owner, managed, link, target, () -> target.setInvul(true), () -> target.setInvul(false), false), "Invulnerable target lost HP");
		final var reflect = SkillData.getInstance().getSkill(948, 1);
		final double hp = link.getCurrentHp();
		check(refusedSwing(owner, managed, link, target, () -> reflect.applyEffects(target, target),
			() -> target.stopSkillEffects(SkillFinishType.REMOVED, reflect.getId()), true) && link.getCurrentHp() < hp, "Native reflect did not commit both HP transitions");
		System.out.println("LINKED042_NATIVE_REFUSALS staleAssignment=true detached=true staleTargetLife=true zero=true reflected=true");
	}

	private static boolean refusedSwing(Player owner, Managed managed, Summon link, Monster target, Runnable intervene, Runnable reset,
		boolean expectDamage) throws Exception
	{
		final var prior = managed.scope.evidence().lastLinkedAttack();
		for (int attempt = 0; attempt < (expectDamage ? 8 : 2); attempt++)
		{
			await(() -> !link.isAttackDisabled(), "negative swing readiness");
			target.setCurrentHp(target.getMaxHp());
			final double hp = target.getCurrentHp();
			PlayerNativeWork.run(owner, "native042-negative-attack", () -> link.doAttack(target));
			try
			{
				intervene.run();
				Thread.sleep(Math.max(100, link.calculateTimeBetweenAttacks() + 75));
				check(managed.scope.evidence().lastLinkedAttack() == prior, "Refused action wrote a linked receipt");
				if (target.getCurrentHp() < hp) { return true; }
			}
			finally { reset.run(); }
		}
		return false;
	}

	private static Receipt land(Player owner, Managed managed, Creature source, Monster target) throws Exception
	{
		final var previous = managed.scope.evidence().lastLinkedAttack();
		final double before = target.getCurrentHp();
		for (int i = 0; i < 8 && managed.scope.evidence().lastLinkedAttack() == previous; i++)
		{
			PlayerNativeWork.run(owner, "native042-attack", () -> source.doAttack(target));
			Thread.sleep(Math.max(100, source.calculateTimeBetweenAttacks() + 75));
		}
		final var receipt = managed.scope.evidence().lastLinkedAttack();
		if (receipt == null || receipt == previous || receipt.action().identity().actor() != source.getObjectId() || receipt.hp() <= 0)
		{
			final var link = owner.getSummon();
			throw new AssertionError("No native receipt: source=" + source.getClass().getSimpleName() + " target=" + target.getId()
				+ " hp=" + before + "/" + target.getCurrentHp() + " selected=" + (source.getTarget() == target)
				+ " ownerEvidence=" + (PlayerNativeWork.observationEvidence(owner) != null) + " world=" + (World.getInstance().findObject(link.getObjectId()) == link)
				+ " mortal=" + target.isMortal() + " gear=" + PhantomCombatStockLoadout.capture(owner).status() + " gen=" + link.getNativeLinkGeneration()
				+ " targetEffects=" + target.getEffectList().getEffects().stream().filter(e -> e.isInUse()).map(e -> e.getSkill().getId()).toList()
				+ " sourceEffects=" + source.getEffectList().getEffects().stream().filter(e -> e.isInUse()).map(e -> e.getSkill().getId()).toList()
				+ " ownerEffects=" + owner.getEffectList().getEffects().stream().filter(e -> e.isInUse()).map(e -> e.getSkill().getId()).toList());
		}
		return receipt;
	}

	private static void await(BooleanSupplier test, String description) throws InterruptedException
	{
		final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(40);
		while (!test.getAsBoolean() && System.nanoTime() < until) { Thread.sleep(30); }
		check(test.getAsBoolean(), "Timed out: " + description);
	}

	private static void check(boolean condition, String message)
	{
		if (!condition) { throw new AssertionError(message); }
	}
}
