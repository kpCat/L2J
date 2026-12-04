package org.l2jmobius.gameserver.phantoms.combat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.SplittableRandom;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.config.RatesConfig;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.model.actor.Player;
import org.l2jmobius.gameserver.model.actor.PlayerNativeWork;
import org.l2jmobius.gameserver.model.actor.Summon;
import org.l2jmobius.gameserver.model.actor.instance.Monster;
import org.l2jmobius.gameserver.model.actor.instance.Pet;
import org.l2jmobius.gameserver.model.actor.instance.Servitor;
import org.l2jmobius.gameserver.model.item.EtcItem;
import org.l2jmobius.gameserver.model.item.enums.ShotType;
import org.l2jmobius.gameserver.model.item.instance.Item;
import org.l2jmobius.gameserver.model.skill.Skill;
import org.l2jmobius.gameserver.model.stats.Formulas;
import org.l2jmobius.gameserver.phantoms.background.L2jPhantomBackgroundAuthority;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundModel.CastCycle;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.CombatFacts;
import org.l2jmobius.gameserver.phantoms.background.PhantomBackgroundState.ModelKind;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Acquisition;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Context;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Effects;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatKnowledge.Subject;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatLinkedScenarios.Proposal;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Move;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Observation;
import org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScalarTraining.Outcome;
import org.l2jmobius.gameserver.phantoms.combat.PhantomTacticalCombat.Kind;
import org.l2jmobius.gameserver.phantoms.progression.PhantomProgressionModel.SkillRef;

/** Bounded stock melee PvE with two independently timed participants and one target. No native state is mutated. */
public final class PhantomCombatLinkedTraining
{
	public enum End { ABSENT, ACTIVE, ACTIVATION_REFUSED, UPKEEP_SHORTAGE, STARVING, LIFETIME, DEATH }
	public record Result(Outcome outcome, long millis, double ownerHp, double ownerMp, double linkedHp, double linkedMp,
		double targetHp, double ownerDamage, double linkedDamage, int ownerActions, int linkedActions,
		int activationItems, long upkeepItems, int food, int remainingFeed, End linkedEnd, long linkedStoppedAt, long lastLinkedIssue,
		long lastLinkedImpact, List<Observation> observations)
	{
		public Result { observations = List.copyOf(observations); }
	}
	public record Pair(double startingHp, double startingMp, Result ownerOnly, Result coupled) { }
	public record StockExperience(double servitorOwnerMultiplier, int petOwnerExpTaken, long petExperienceThreshold) { }
	private record Activation(long millis, double mp, int item, int count, long available, long reuse) { }
	private record Feed(int item, long available, int current, int maximum, int hungry, int idle, int battle, int restore) { }
	private record Basic(int hit, double crit, double damage, double critical) { }
	private record Body(Subject subject, double hp, double mp, double incoming, Move ordinary, Move direct, Basic basic) { }

	public static final class Preparation
	{
		private final Player _owner;
		private final Monster _target;
		private final PhantomCombatScenarioGenerator _generator;
		private final PhantomCombatScalarTraining.Fixture _solo;
		private final String _stock;
		private final Proposal _proposal;
		private final Item _control;
		private final Item _weapon;
		private final PlayerNativeWork.Owner _authority;
		private final Activation _activation;

		private Preparation(Player owner, Monster target, PhantomCombatScenarioGenerator generator, PhantomCombatScalarTraining.Fixture solo, String stock, Proposal proposal,
			Item control, Activation activation)
		{
			_owner = owner;
			_target = target;
			_generator = generator;
			_solo = solo;
			_stock = stock;
			_proposal = proposal;
			_control = control;
			_weapon = owner.getActiveWeaponInstance();
			_authority = owner.getNativeWorkOwner();
			_activation = activation;
		}
	}

	public static final class Fixture
	{
		private final PhantomCombatScalarTraining.Fixture _solo;
		private final String _stock, _fingerprint;
		private final Proposal _proposal;
		private final Body _owner, _linked;
		private final Activation _activation;
		private final long _upkeep, _lifetime, _upkeepDelay;
		private final Feed _feed;
		private final StockExperience _experience;

		private Fixture(Preparation prep, Body owner, Body linked, long upkeep, long lifetime, long upkeepDelay, Feed feed, StockExperience experience)
		{
			_solo = prep._solo;
			_stock = prep._stock;
			_proposal = prep._proposal;
			_owner = owner;
			_linked = linked;
			_activation = prep._activation;
			_upkeep = upkeep;
			_lifetime = lifetime;
			_upkeepDelay = upkeepDelay;
			_feed = feed;
			_experience = experience;
			_fingerprint = PhantomCombatScenarioGenerator.digest("coupled/042/1/" + _stock + "/" + _solo.fingerprint() + "/"
				+ _proposal.identity() + "/" + owner + "/" + linked + "/" + _activation + "/" + upkeep + "/" + lifetime + "/" + upkeepDelay + "/" + feed + "/" + experience);
		}

		public String fingerprint() { return _fingerprint; }
		public Proposal proposal() { return _proposal; }
		public StockExperience stockExperience() { return _experience; }
		public PhantomCombatKnowledge.Skill linkedBasic() { return _linked.ordinary().skill(); }
		public PhantomCombatKnowledge.Skill linkedSkill() { return _linked.direct() == null ? null : _linked.direct().skill(); }
		String catalog() { return _stock; }
		PhantomCombatScalarTraining.Fixture solo() { return _solo; }
		Move coverageMove() { return _linked.ordinary(); }
		Context coverageContext(int bucket) { return context(_linked.subject(), _linked.ordinary(), bucket, 0); }

		private Context context(Subject subject, Move move, int bucket, int previous)
		{
			final Context base = _solo.context(_owner.ordinary(), bucket, previous);
			final int equipment = subject == Subject.OWNER_ONLY ? base.equipmentTraits()
				: (int) PhantomCombatScalarTraining.definition(base.equipmentTraits() + "/" + _proposal.identity());
			return subject.in(new Context(base.route(), base.classId(), base.levelBand(), base.gear(), base.target(), base.targetGear(),
				bucket, base.situation(), move.effects(), null, previous, base.observedLevel(), equipment,
				(subject == Subject.OWNER || subject == Subject.OWNER_ONLY) && move.id() != 0 ? Acquisition.CLASS_TREE : Acquisition.OTHER_NATIVE));
		}
	}

	private PhantomCombatLinkedTraining() { }

	/** Check activation while the owner slot is vacant. Control items remain owned throughout the fixture. */
	public static Preparation prepare(PhantomCombatLinkedScenarios stock, Player owner, Monster target, Proposal proposal, SkillRef buff)
	{
		final var solo = PhantomCombatScalarTraining.captureGraded(stock.generator(), owner, target, buff);
		if (!proposal.combat() || solo.basic().family().isRanged() || target.hasMinions() || target.getLeader() != null
			|| !stock.options(solo.actor()).contains(proposal)) { throw new IllegalArgumentException("LINKED_PROPOSAL_ONLY"); }
		final var skill = SkillData.getInstance().getSkill(proposal.rank().skillId(), proposal.rank().skillLevel());
		final Item control = proposal.fromControlItem() ? owner.getInventory().getItemByItemId(proposal.pet().controlItemId()) : null;
		if (skill == null || owner.isSkillDisabled(skill) || skill.getHpConsume() != 0 || skill.getChargeConsumeCount() != 0
			|| skill.getMaxSoulConsumeCount() != 0 || !skill.checkCondition(owner, owner, proposal.fromControlItem())
			|| (proposal.fromControlItem() ? control == null || control.getCount() != 1 : owner.getKnownSkill(skill.getId()) != skill))
		{ throw new IllegalArgumentException("LINKED_ACTIVATION_NOT_ACQUIRED"); }
		final double mp = owner.getStat().getMpInitialConsume(skill) + owner.getStat().getMpConsume(skill);
		final int item = skill.getItemConsumeId();
		final int count = skill.getItemConsumeCount();
		final long available = item == 0 ? 0 : owner.getInventory().getInventoryItemCount(item, -1);
		final long delay = Math.max(1, owner.calculateSkillCastTime(skill));
		return new Preparation(owner, target, stock.generator(), solo, stock.fingerprint(), proposal, control,
			new Activation(delay, mp, item, count, available, skill.getReuseDelay()));
	}

	/** The incarnation must be a stock controlled actor linked to the same unpublished owner. */
	public static Fixture capture(Preparation prep, Summon link)
	{
		final var owner = prep._owner;
		final var target = prep._target;
		final var stock = prep._proposal;
		int range = link.getPhysicalAttackRange() + link.getTemplate().getCollisionRadius();
		range += target.getTemplate().getCollisionRadius();
		if (DatabaseFactory.isInitialized() || owner.isSpawned() || link.isSpawned() || target.isSpawned()
			|| owner.isAlikeDead() || link.isAlikeDead() || target.isAlikeDead() || owner.getNativeWorkOwner() != prep._authority || !prep._authority.isCurrent()
			|| owner.getActiveClass() != prep._solo.actor().classId() || owner.getLevel() != prep._solo.actor().level() || owner.getActiveWeaponInstance() != prep._weapon
			|| !singleHit(link) || link.getActiveWeaponItem() != null
			|| !PhantomNativePetRolePolicy.allowAttack(owner, link) || link.getTemplate() != NpcData.getInstance().getTemplate(stock.npc())
			|| link.getLevel() != stock.level() || link.getInstanceId() != target.getInstanceId() || owner.getInstanceId() != target.getInstanceId()
			|| !link.isInsideRadius2D(target, range) || !GeoEngine.getInstance().canSeeTarget(link, target)
			|| link.getEffectList().getEffects().stream().anyMatch(effect -> effect.isInUse())
			|| link.isChargedShot(ShotType.SOULSHOTS) || link.isChargedShot(ShotType.SPIRITSHOTS) || link.isChargedShot(ShotType.BLESSED_SPIRITSHOTS))
		{ throw new IllegalArgumentException("LINKED_STOCK_CAPTURE_REFUSED"); }
		final var solo = prep._solo;
		if (!PhantomCombatScalarTraining.captureLinkedOwner(prep._generator, owner, target, solo.buff(), link).fingerprint().equals(solo.fingerprint()))
		{ throw new IllegalArgumentException("LINKED_OWNER_OR_TARGET_CHANGED_DURING_CAPTURE"); }
		final Subject subject;
		final long upkeep, lifetime, upkeepDelay;
		final Feed feed;
		final StockExperience experience;
		final var fact = stock.summon();
		if (link instanceof Servitor servitor && stock.role() == PhantomCombatLinkedScenarios.Role.SERVITOR
			&& servitor.getReferenceSkill() == fact.skillId() && servitor.getReferenceSkillRank() == fact.skillLevel() && servitor.getLifeTime() == fact.lifetimeMillis()
			&& servitor.getItemConsume().getId() == fact.upkeepItemId() && servitor.getItemConsume().getCount() == fact.upkeepItemCount()
			&& (fact.upkeepItemId() == 0 || servitor.getItemConsumeInterval() == fact.upkeepIntervalMillis())
			&& Math.abs(servitor.getExpMultiplier() - fact.expMultiplier()) < 0.000001)
		{
			subject = Subject.SERVITOR;
			upkeep = owner.getInventory().getInventoryItemCount(fact.upkeepItemId(), -1);
			lifetime = (servitor.getLifeTime() / 5000L) * 5000;
			upkeepDelay = fact.upkeepItemId() > 0 ? ((fact.upkeepIntervalMillis() + 4999L) / 5000L) * 5000 : Long.MAX_VALUE;
			feed = null;
			experience = new StockExperience(fact.expMultiplier(), -1, -1);
		}
		else if (link instanceof Pet pet && prep._control != null && pet.getControlItem() == prep._control && !pet.isUncontrollable()
			&& stock.role() == PhantomCombatLinkedScenarios.Role.COMBAT_PET && pet.getLevel() - owner.getLevel() <= 20)
		{
			subject = Subject.PET;
			upkeep = 0;
			lifetime = upkeepDelay = Long.MAX_VALUE;
			feed = food(pet, stock);
			experience = new StockExperience(1, pet.getPetLevelData().getOwnerExpTaken(), pet.getPetLevelData().getPetMaxExp());
		}
		else { throw new IllegalArgumentException("LINKED_LIFECYCLE_NOT_CAPTURED"); }
		final var soloBasic = solo.basic();
		final var player = new Body(Subject.OWNER, solo.hp(), solo.mp(), PhantomBackgroundModel.incomingDamage(solo.combat(), solo.target(), 1000),
			solo.move(-1), solo.skills().isEmpty() ? null : solo.move(0),
			new Basic(soloBasic.hitChance(), soloBasic.criticalRate(), soloBasic.damage(), soloBasic.criticalDamage()));
		final var raw = new CombatFacts(ModelKind.MELEE, link.getPAtk(target), link.getMAtk(target, null), link.getPDef(target), link.getMDef(target, null),
			link.getPAtkSpd(), link.getMAtkSpd(), 0, 0, 1, 1, 1, 1, 1, 1, 1);
		final var targetForLink = L2jPhantomBackgroundAuthority.nativePlanningTarget(target, false, link);
		final int interval = link.calculateTimeBetweenAttacks();
		final int hit = (int) Formulas.calcTrainingBasicDamage(link, target, false);
		final int critical = (int) Formulas.calcTrainingBasicDamage(link, target, true);
		if (hit <= 0 || critical <= 0 || interval < 2) { throw new IllegalArgumentException("UNKNOWN_LINKED_BASIC"); }
		final long definition = PhantomCombatScalarTraining.definition("042/basic/" + prep._stock + "/" + stock.identity());
		final var basic = new Move(PhantomCombatKnowledge.Skill.basicAttack(definition), 0, Kind.PHYSICAL,
			new CastCycle(hit, interval / 2, interval), 0, hit, Effects.EMPTY);
		final var body = new Body(subject, link.getMaxHp(), link.getMaxMp(), PhantomBackgroundModel.incomingDamage(raw, targetForLink, 1000),
			basic, direct(prep, link, targetForLink, raw), new Basic(Formulas.physicalHitChance(link, target, false),
				Formulas.physicalCriticalRate(link, target), hit, critical));
		return new Fixture(prep, player, body, upkeep, lifetime, upkeepDelay, feed, experience);
	}

	private static boolean singleHit(Summon link)
	{
		return switch (link.getAttackType())
		{
			case BOW, CROSSBOW, DUAL, DUALFIST, DUALDAGGER, POLE -> false;
			default -> true;
		};
	}

	private static Move direct(Preparation prep, Summon link, PhantomBackgroundModel.Target target, CombatFacts base)
	{
		for (Skill skill : prep._proposal.commandSkills())
		{
			final var rank = new SkillRef(skill.getId(), skill.getLevel());
			if (skill != SkillData.getInstance().getSkill(rank.skillId(), rank.skillLevel()) || skill.getHpConsume() != 0 || skill.getItemConsumeCount() != 0
				|| skill.getChargeConsumeCount() != 0 || skill.getMaxSoulConsumeCount() != 0 || link.isSkillDisabled(skill)
				|| !skill.checkCondition(link, prep._target, false) || !skill.checkCondition(link, prep._target, true)
				|| skill.getCastRange() > 0 && link.calculateDistance3D(prep._target) > skill.getCastRange()) { continue; }
			final var mechanics = PhantomNativeCombatCapability.targetBound(PhantomNativeCombatCapability.mechanics(skill), link.getLevel(), target.level());
			if (mechanics == null || mechanics.drainRatio() != 0 || !PhantomNativeCombatCapability.magicLevelReady(mechanics, link.getLevel(), target.level())) { continue; }
			final var combat = new CombatFacts(base.modelKind(), base.physicalOffense(), link.getMAtk(prep._target, skill), base.physicalDefense(),
				base.magicDefense(), base.attackSpeed(), base.castSpeed(), 0, 0, 1, 1, 1, 1, 1, 1, 1);
			final var cycle = PhantomBackgroundModel.estimateCastCycle(combat, target, mechanics);
			if (cycle.isEmpty() || cycle.get().castMillis() > PhantomCombatScalarTraining.MAX_MILLIS) { continue; }
			final long definition = PhantomCombatScalarTraining.definition("042/direct/" + prep._stock + "/" + prep._proposal.identity() + "/" + rank);
			return new Move(new PhantomCombatKnowledge.Skill(rank.skillId(), rank.skillLevel(), definition), skill.getReuseHashCode(),
				skill.isMagic() ? Kind.MAGIC : Kind.PHYSICAL, cycle.get(), link.getStat().getMpInitialConsume(skill) + link.getStat().getMpConsume(skill),
				cycle.get().damagePerCast(), Effects.EMPTY);
		}
		return null;
	}

	private static Feed food(Pet pet, Proposal stock)
	{
		final var level = pet.getPetLevelData();
		final int id = stock.pet().foodItemIds().stream().filter(pet::canEatFoodId).mapToInt(Integer::intValue).min().orElseThrow();
		if (!(ItemData.getInstance().getTemplate(id) instanceof EtcItem food) || !"PetFood".equals(food.getHandlerName())
			|| food.getSkills().length != 1 || level.getPetMaxFeed() <= 0 || level.getPetFeedBattle() <= 0)
		{ throw new IllegalArgumentException("UNKNOWN_PET_FOOD"); }
		final var skill = food.getSkills()[0].getSkill();
		final int restore = skill == null ? 0 : skill.getFeed() * RatesConfig.PET_FOOD_RATE;
		if (restore <= 0 || stock.pet().foodItemIds().stream().anyMatch(other -> other != id && pet.getInventory().getInventoryItemCount(other, -1) > 0))
		{ throw new IllegalArgumentException("UNKNOWN_PET_FEED_EFFECT"); }
		return new Feed(id, pet.getInventory().getInventoryItemCount(id, -1), pet.getCurrentFed(), level.getPetMaxFeed(),
			(int) Math.ceil((stock.pet().hungryLimit() / 100f) * level.getPetMaxFeed()), level.getPetFeedNormal(), level.getPetFeedBattle(), restore);
	}

	public static Pair compare(Fixture fixture, long seed)
	{
		final var random = new SplittableRandom(seed);
		final double hp = Math.max(1, fixture._owner.hp() * random.nextDouble(0.18, 1));
		final double mp = fixture._owner.mp() * random.nextDouble(0.02, 1);
		return new Pair(hp, mp, simulate(fixture, hp, mp, seed, false), simulate(fixture, hp, mp, seed, true));
	}

	private static final class Lane
	{
		final Body body;
		final SplittableRandom random;
		final HashSet<PhantomCombatKnowledge.Skill> seen = new HashSet<>();
		double hp, mp, damage;
		int actions, previous, band;
		long swing, direct, ready, impact = Long.MAX_VALUE;
		long lastIssue = -1, lastImpact = -1;
		Move move;

		Lane(Body body, double hp, double mp, long seed)
		{
			this.body = body;
			this.hp = hp;
			this.mp = mp;
			random = new SplittableRandom(seed);
		}

		void issue(long now)
		{
			final var skill = body.direct();
			move = skill != null && actions > 0 && direct <= now && mp >= skill.mp() ? skill : swing <= now ? body.ordinary() : null;
			if (move == null) { ready = Math.min(swing, skill != null && mp >= skill.mp() ? direct : Long.MAX_VALUE); return; }
			band = (int) Math.min(3, 4 * mp / Math.max(1, body.mp()));
			mp -= move.mp();
			impact = now + move.cycle().castMillis();
			lastIssue = now;
			if (move == skill) { direct = now + move.cycle().intervalMillis(); }
			else { swing = now + move.cycle().intervalMillis(); }
			ready = impact;
			actions++;
		}

		double land(Fixture fixture, Subject subject, double enemy, List<Observation> observations)
		{
			lastImpact = impact;
			impact = Long.MAX_VALUE;
			double amount = move.cycle().damagePerCast();
			if (move == body.ordinary())
			{
				if (body.basic().hit() < random.nextInt(1000)) { return 0; }
				amount = body.basic().crit() > random.nextInt(1000) ? body.basic().critical() : body.basic().damage();
			}
			amount = Math.min(enemy, amount);
			damage += amount;
			if (amount > 0 && seen.add(move.skill()))
			{
				final int preceding = previous == move.id() ? 0 : previous;
				observations.add(new Observation(move.skill(), fixture.context(subject, move, band, preceding), Math.min(enemy, move.forecast()), amount));
			}
			previous = move.id() == 0 ? PhantomCombatKnowledge.BASIC_ATTACK_SEQUENCE : move.id();
			return amount;
		}
	}

	private static Result simulate(Fixture fixture, double hp, double mp, long seed, boolean coupled)
	{
		final var activation = fixture._activation;
		final boolean affordable = coupled && mp >= activation.mp() && activation.available() >= activation.count();
		final var owner = new Lane(fixture._owner, hp, mp - (affordable ? activation.mp() : 0), seed);
		final var link = new Lane(fixture._linked, fixture._linked.hp(), fixture._linked.mp(), ~seed);
		owner.ready = affordable ? activation.millis() : 0;
		link.ready = affordable ? activation.millis() : Long.MAX_VALUE;
		final long deadline = PhantomCombatScalarTraining.MAX_MILLIS;
		long expire = affordable && fixture._lifetime != Long.MAX_VALUE ? activation.millis() + fixture._lifetime : Long.MAX_VALUE;
		long upkeep = affordable && fixture._upkeepDelay != Long.MAX_VALUE ? activation.millis() + Math.max(0, fixture._upkeepDelay - 5000) : Long.MAX_VALUE;
		final long reserve = fixture._upkeep - (affordable && fixture._upkeepDelay != Long.MAX_VALUE
			&& fixture._proposal.summon().upkeepItemId() == activation.item() ? activation.count() : 0);
		final Feed food = fixture._feed;
		long nextFeed = affordable && food != null ? activation.millis() + 10_000 : Long.MAX_VALUE;
		int fed = food == null ? 0 : food.current();
		int foodSpent = 0;
		long upkeepSpent = 0;
		End end = coupled ? affordable ? End.ACTIVE : End.ACTIVATION_REFUSED : End.ABSENT;
		long stopped = end == End.ACTIVATION_REFUSED ? 0 : -1;
		// The bounded fixture prepares out of combat and starts target exposure with the first landed action.
		long now = 0, incoming = Long.MAX_VALUE;
		double enemy = fixture._solo.target().maximumHp();
		Lane focus = owner;
		final var observations = new ArrayList<Observation>();
		while (enemy > 0 && owner.hp > 0)
		{
			now = Math.min(Math.min(Math.min(owner.ready, link.ready), Math.min(owner.impact, link.impact)),
				Math.min(Math.min(upkeep, nextFeed), Math.min(expire, incoming)));
			if (now > deadline) { now = deadline; break; }
			if (end == End.ACTIVE && now == expire) { end = End.LIFETIME; }
			if (end == End.ACTIVE && now == upkeep)
			{
				final long cost = fixture._proposal.summon().upkeepItemCount();
				if (reserve - upkeepSpent < cost) { end = End.UPKEEP_SHORTAGE; }
				else { upkeepSpent += cost; upkeep += fixture._upkeepDelay; }
			}
			if (end == End.ACTIVE && now == nextFeed)
			{
				fed = Math.max(0, fed - (link.impact != Long.MAX_VALUE || link.swing > now ? food.battle() : food.idle()));
				if (fed == 0) { end = End.STARVING; }
				else if (fed < food.hungry() && foodSpent < food.available()) { foodSpent++; fed = Math.min(food.maximum(), fed + food.restore()); }
				nextFeed += 10_000;
			}
			if (now == incoming)
			{
				if (end != End.ACTIVE) { focus = owner; }
				focus.hp = Math.max(0, focus.hp - focus.body.incoming());
				if (focus == link && link.hp == 0) { end = End.DEATH; }
				incoming += 1000;
			}
			if (end != End.ACTIVE)
			{
				if (affordable && stopped < 0) { stopped = now; }
				link.ready = link.impact = upkeep = nextFeed = expire = Long.MAX_VALUE;
			}
			if (owner.hp == 0) { break; }
			if (now == owner.impact)
			{
				final double hit = owner.land(fixture, coupled ? Subject.OWNER : Subject.OWNER_ONLY, enemy, observations);
				enemy -= hit;
				if (hit > 0)
				{
					focus = owner;
					if (incoming == Long.MAX_VALUE) { incoming = now + 1000; }
				}
			}
			if (enemy > 0 && now == link.impact)
			{
				final double hit = link.land(fixture, link.body.subject(), enemy, observations);
				enemy -= hit;
				if (hit > 0)
				{
					focus = link;
					if (incoming == Long.MAX_VALUE) { incoming = now + 1000; }
				}
			}
			if (enemy == 0 || now == deadline) { break; }
			if (now == owner.ready) { owner.issue(now); }
			if (now == link.ready) { link.issue(now); }
		}
		return new Result(enemy == 0 ? Outcome.KILL : owner.hp == 0 ? Outcome.DEATH : Outcome.LIMIT, now, owner.hp, owner.mp,
			end == End.ACTIVE ? link.hp : 0, end == End.ACTIVE ? link.mp : 0, enemy, owner.damage, link.damage, owner.actions,
			link.actions, affordable ? activation.count() : 0, upkeepSpent, foodSpent, fed, end, stopped, link.lastIssue, link.lastImpact, observations);
	}
}
