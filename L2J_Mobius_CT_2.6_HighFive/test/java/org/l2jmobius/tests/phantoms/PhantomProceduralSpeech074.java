/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.tests.phantoms;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

import org.l2jmobius.gameserver.model.chat.ChatObservationService;
import org.l2jmobius.gameserver.network.enums.ChatType;
import org.l2jmobius.gameserver.phantoms.clan.PhantomClanDirectiveIngressPort;
import org.l2jmobius.gameserver.phantoms.conversation.*;
import org.l2jmobius.gameserver.phantoms.conversation.PhantomConversationModel.*;
import org.l2jmobius.gameserver.phantoms.conversation.PhantomConversationExecutionModel.*;
import org.l2jmobius.gameserver.phantoms.conversation.PhantomConversationExecutionStore.*;
import org.l2jmobius.gameserver.phantoms.conversation.PhantomConversationStore.StoredState;
import org.l2jmobius.gameserver.phantoms.conversation.humanized.*;
import org.l2jmobius.gameserver.phantoms.conversation.humanized.PhantomHumanizedCatalog.*;
import org.l2jmobius.gameserver.phantoms.decision.PhantomDomainRef;
import org.l2jmobius.gameserver.phantoms.player.PhantomIdentityLeaseRegistry;
import org.l2jmobius.gameserver.phantoms.semantic.understanding.*;
import org.l2jmobius.gameserver.phantoms.semantic.understanding.PhantomSemanticModel.*;
import org.l2jmobius.gameserver.phantoms.social.PhantomSocialCatalog;
import org.l2jmobius.gameserver.phantoms.social.PhantomSocialService;
import org.l2jmobius.gameserver.phantoms.social.PhantomSocialModel.*;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyRoleMatcher;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyRoleCatalog;
import org.l2jmobius.gameserver.phantoms.party.model.PhantomPartyModel.*;
import org.l2jmobius.gameserver.phantoms.conversation.PhantomConversationExecutionPort.*;

/** DB-free operator probe. Only persistence, external snapshots and the final packet sink are substituted. */
public final class PhantomProceduralSpeech074
{
	private static final int OBSERVER = 740731;
	private static final ChatObservationService CHAT = ChatObservationService.getInstance();
	private static final Path DATA = Path.of("dist/game/data/phantoms");
	private static final PhantomConversationCatalog CATALOG = PhantomConversationCatalog.load(DATA.resolve("conversation/high-five-ru-conversation-v3.xml"), DATA.resolve("conversation/high-five-ru-conversation-corpus-v1.tsv"));
	private static final PhantomHumanizedCatalog HUMAN = PhantomHumanizedCatalog.loadV3(DATA, false);
	private static final PhantomSocialCatalog SOCIAL = PhantomSocialCatalog.load(DATA.resolve("social/high-five-social-v1.xml"));
	private static final PhantomSemanticPack SEMANTIC = PhantomSemanticPack.load(DATA.resolve("semantic/high-five-ru-semantic-v3.xml"), DATA.resolve("semantic/high-five-ru-corpus-v3.tsv"), PhantomSemanticSuite.authority());
	private static final PhantomConversationExecutionCatalog EXEC = PhantomConversationExecutionCatalog.load(DATA.resolve("conversation/high-five-ru-conversation-execution-v4.xml"));

	private static final PhantomPartyRoleMatcher ROLES = new PhantomPartyRoleMatcher(PhantomPartyRoleCatalog.load(DATA.resolve("party/high-five-party-roles-v1.xml")));
	private static PartySpeechPack pack;

	public static void main(String[] args) throws Exception
	{
		if (args.length > 1)
		{
			pack = PartySpeechPack.open(true, Path.of(args[1])).orElseThrow();
			System.out.println("PWS/1|" + pack.hash());
		}
		final var expected = List.of("FIT", "REFUSE", "CLARIFY", "CLARIFY", "ASK", "DOUBT", "FULL", "FIT", "REFUSE", "REFUSE", "FIT", "CLARIFY", "-", "-");
		final var claims = List.of("SELF.HEAL", "SELF.DAMAGE", "OTHER", "OTHER", "QUESTION", "UNCERTAIN", "SELF.HEAL",
			"SELF.DAMAGE", "SELF.DAMAGE", "SELF.DAMAGE", "SELF.HEAL", "NEGATED", "-", "-");
		final var voices = new java.util.HashSet<String>();
		int i = 0;
		for (String row : Files.readAllLines(Path.of(args[0])))
		{
			try (var scene = new Scene(++i))
			{
				if (i == 8) { scene.free = 2; }
				if (i == 13) { scene.listed = false; }
				int step = 0;
				for (String input : row.split("\t"))
				{
					if ((step == 1) && (i == 7)) { scene.free = 0; }
					if ((step == 1) && (i == 14)) { scene.group = "second"; }
					final var response = scene.say(input, 101, ChatType.WHISPER);
					final String act = evidence(response, "speech.act");
					final String text = response == null ? "—" : response.renderedText();
					System.out.println(i + "\t" + input + "\t" + text + "\t" + act + "\t" + evidence(response, "speech.parts") + "\t" +
						evidence(response, "speech.voice") + "\t" + evidence(response, "speech.claim") + "\t" + evidence(response, "speech.attempts") + "\t" + evidence(response, "speech.roster"));
					final String want = (pack == null) ? "-" : (step == 1) ? expected.get(i - 1) : (i == 8) ? "SPOTS" : (i == 13) ? "UNKNOWN" : "ASK";
					check(act.equals(want), i + " " + input + " expected " + want + " " + response);
					if (!act.equals("-"))
					{
						check(evidence(response, "speech.claim").equals(step == 0 ? "JOIN" : claims.get(i - 1)), "attribution " + input);
						voices.add(evidence(response, "speech.voice"));
						check(response.proposal() == null && !text.contains("{") && !text.contains("  ") && !text.contains("инвайт"), "unsafe " + text);
						if (act.equals("ASK") || act.equals("REFUSE")) { check(text.contains("хил") && !text.contains("дд"), "wrong role"); }
						if (act.equals("SPOTS")) { check(text.contains("два места"), "capacity"); }
						if (act.equals("FULL")) { check(text.contains("фул") || text.contains("мест нет"), "full"); }
					}
					step++;
				}
				check(step == 2, "two turns required");
			}
		}
		check(i == expected.size(), "missing holdout");
		if (pack != null)
		{
			check(voices.stream().map(v -> v.substring(0, v.indexOf('.'))).distinct().count() >= 3, "voice diversity");
			check(voices.stream().anyMatch(v -> v.endsWith(".TRUSTED") || v.endsWith(".FAMILIAR")) &&
				voices.stream().anyMatch(v -> v.endsWith(".UNKNOWN")), "relationship coverage");
		}
		if (args.length > 2)
		{
			regressions();
			contentChecks(Path.of(args[1]), Path.of(args[2]));
		}
	}

	private static void contentChecks(Path source, Path scratch) throws Exception
	{
		final String wire = Files.readString(source);
		final Path trial = Files.createTempFile(scratch, "speech-", ".pws");
		final PartySpeechPack accepted = pack;
		try
		{
			check(PartySpeechPack.open(false, source).isEmpty(), "OFF");
			check(PartySpeechPack.open(true, trial.resolveSibling("absent.pws")).isEmpty(), "missing");
			final int body = wire.indexOf('\n') + 1;
			final String sourceText = wire.substring(body);
			final String dictionary = wire.substring(0, body - 1).split("\\|")[2];
			final String cycle = sourceText.replace("нужен {nom}", "нужен {need}");
			final String altered = sourceText.replace("биш,бишем", "биш,друг");
			for (String broken : List.of(wire.replace("Насчёт", "Насчет"), wire.replace("PWS/1", "PWS/2"), wire.substring(0, body),
				envelope(altered, dictionary), envelope(cycle, dictionary), envelope(sourceText.replace("Ты кем?", "/invite"), dictionary)))
			{
				check(!broken.equals(wire), "negative control");
				Files.writeString(trial, broken);
				pack = PartySpeechPack.open(true, trial).orElse(null);
				check(pack == null, "corrupt activated");
				try (var scene = new Scene(1)) { check(scene.ask("В каты возьмёте?").responseAct().equals("no_response.unsupported"), "fallback"); }
			}
			final StringBuilder extra = new StringBuilder(sourceText);
			for (String voice : List.of("calm", "open", "direct", "empathetic"))
			{
				for (String relation : List.of("any", "friend"))
				{
					for (int n = 0; n < 8; n++)
					{
						final String id = voice + "." + relation + "." + n;
						final var subject = List.of("Про каты", "Насчёт кат", "Про поход", "Насчёт пати").get(List.of("calm", "open", "direct", "empathetic").indexOf(voice));
						final var ending = List.of("пока не знаю", "ещё не решил", "пока неясно", "не в курсе", "пока тишина", "пока непонятно", "не скажу", "без понятия").get(n);
						extra.append("part|extra.").append(id).append("|UNKNOWN|").append(voice).append('|').append(relation)
							.append('|').append(subject).append(" — ").append(ending).append(relation.equals("friend") ? ", дружище" : "").append("|editor\n");
					}
				}
			}
			Files.writeString(trial, envelope(extra.toString(), dictionary));
			final var larger = PartySpeechPack.load(trial);
			check(benchmark(accepted, Files.size(source)) == benchmark(larger, Files.size(trial)), "irrelevant bucket");
		}
		finally
		{
			pack = accepted;
			Files.deleteIfExists(trial);
		}
	}

	private static String envelope(String body, String dictionary)
	{
		return "PWS/1|" + PhantomConversationModel.sha256(body).toLowerCase(java.util.Locale.ROOT) + "|" + dictionary + "\n" + body;
	}

	private static int benchmark(PartySpeechPack data, long bytes)
	{
		int attempts = 0;
		int fingerprint = 0;
		final long start = System.nanoTime();
		for (int i = 0; i < 1000; i++)
		{
			final var line = data.render(PartySpeechPack.Act.ASK, PartySpeechPack.Role.HEAL, 1, "direct", false, OBSERVER + i, "", "").orElseThrow();
			attempts += line.examined();
			fingerprint = (31 * fingerprint) + line.hashCode();
			check(!line.text().contains("нужен хила") && !line.text().contains("ищем хил ") && !line.text().contains("{") &&
				(line.text().length() <= 100) && (line.text().getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 240), "grammar/bounds");
		}
		System.out.println("RENDER bytes=" + bytes + " attempts=" + attempts + " ns=" + (System.nanoTime() - start) + " fingerprint=" + fingerprint);
		return fingerprint;
	}

	private static String evidence(ConversationResponsePlan plan, String key)
	{
		return plan == null ? "-" : plan.evidence().stream().filter(e -> e.key().equals(key)).map(ConversationEvidence::value).findFirst().orElse("-");
	}

	private static void regressions() throws Exception
	{
		final String join = "В каты возьмёте?";
		try (var s = new Scene(1))
		{
			final var first = s.ask(join);
			final var replay = new ChatObservationService.DeliveredObservation(s.last, OBSERVER, "Тихон");
			s.conversation.onDelivered(replay);
			s.conversation.onPulse();
			check(s.conversation.snapshot().duplicates() > 0 && s.deliveries == 1, "replay");
			final var again = s.ask(join);
			check(!evidence(first, "speech.parts").equals(evidence(again, "speech.parts")) && !first.renderedText().equals(again.renderedText()), "repeat");
			check(s.ask("стой здесь").proposal().proposalKey().equals("party.hold"), "functional");
			check(s.ask("бафни меня").proposal().proposalKey().equals("party.support"), "support");
			check(evidence(s.ask("В каты к нам пойдёшь?"), "speech.act").equals("-"), "direction");
			check(evidence(s.ask("друга в каты возьмёте?"), "speech.act").equals("-"), "third party");
			final int before = s.deliveries;
			try (var dispatch = CHAT.openGeneratedSocialDispatch(102, "Мир", ChatType.WHISPER, "Тихон", join, s.minute++ * 60000, OBSERVER))
			{
				CHAT.publishDelivered(dispatch.descriptor(), 102, ChatType.WHISPER, join, OBSERVER, "Тихон");
			}
			for (int i = 0; i < 32; i++) { s.conversation.onPulse(); }
			check(s.deliveries == before && s.plans.size() == 1, "generated loop");
		}
		try (var s = new Scene(1))
		{
			s.ask(join);
			check(evidence(s.say("я биш", 102, ChatType.WHISPER), "speech.act").equals("-"), "peer leak");
			check(evidence(s.say("я биш", 101, ChatType.PARTY), "speech.act").equals("-"), "channel leak");
			s.minute += 6;
			check(evidence(s.ask("я биш"), "speech.act").equals("-"), "expired");
			s.ask(join);
			s.minute--;
			check(s.ask(join) == null, "cooldown");
			s.stale = true;
			check(evidence(s.ask(join), "speech.act").equals("UNKNOWN"), "stale");
		}
		try (var s = new Scene(2))
		{
			s.noLeader = true;
			check(evidence(s.ask(join), "speech.act").equals("UNKNOWN"), "not leader");
			s.noLeader = false;
			s.healer = true;
			check(evidence(s.ask(join), "speech.act").equals("UNKNOWN"), "filled demand");
			s.healer = false;
			s.fail = true;
			s.ask(join);
			s.fail = false;
			check(evidence(s.ask("я биш"), "speech.act").equals("-"), "uncertain delivery");
			s.delay = true;
			s.ask(join);
			s.free = 0;
			check(s.deliver().status() == ResultStatus.STALE, "delayed roster");
			s.ask(join);
			s.conversation.beginStop();
			check(s.deliver().status() == ResultStatus.STALE, "stop");
		}
		try (var s = new Scene(99)) { check(s.ask(join) == null && s.deliveries == 0, "hostile"); }
		try (var s = new Scene(3))
		{
			s.ask(join);
			check(evidence(s.ask("я не биш"), "speech.act").equals("CLARIFY"), "negative");
			check(evidence(s.ask("я бишонок"), "speech.act").equals("-"), "substring");
			check(evidence(s.ask("я биш"), "speech.act").equals("-"), "switch");
			s.free = 2;
			s.ask(join);
			check(evidence(s.ask("я биш"), "speech.act").equals("FIT"), "two roles");
		}
		final int[] sizes = { 1, 2, 4, 5, 8 };
		final String[] counts = { "одно место", "два места", "четыре места", "пять мест", "восемь мест" };
		for (int i = 0; i < sizes.length; i++) { check(PartySpeechPack.places(sizes[i]).equals(counts[i]), "agreement"); }
		System.out.println("PASS PHANTOM-PROCEDURAL-SPEECH-074 seed=740731");
	}

	private static void check(boolean ok, String message)
	{
		if (!ok)
		{
			throw new AssertionError("740731 " + message);
		}
	}

	private static final class Scene implements PhantomConversationService.PersistencePort, PhantomConversationService.ContextPort, AutoCloseable
	{
		final long owner;
		final PhantomIdentityLeaseRegistry.Lease lease = PhantomIdentityLeaseRegistry.getInstance().tryAcquire(OBSERVER, PhantomIdentityLeaseRegistry.OwnerKind.PHANTOM);
		final PhantomSocialTestDoubles.MemoryStore memory = new PhantomSocialTestDoubles.MemoryStore();
		final PhantomSocialService social = new PhantomSocialService(SOCIAL, memory, OBSERVER, 16, () -> 1000L);
		final PhantomSemanticUnderstandingService semantic = PhantomSemanticUnderstandingService.loaded(SEMANTIC);
		final List<ConversationResponsePlan> plans = new ArrayList<>();
		final PhantomConversationService conversation;
		StoredState stored;
		ExecutionEntry pending;
		long minute = 1000;
		int free = 1;
		String group = "first";
		boolean listed = true;
		boolean stale;
		boolean noLeader;
		boolean healer;
		boolean delay;
		boolean fail;
		int deliveries;
		ChatObservationService.DispatchDescriptor last;

		PartySpeechFacts.Listing listing(long profile)
		{
			final var members = new ArrayList<MemberSnapshot>();
			final var leader = MemberRef.phantom(noLeader ? profile + 1 : profile, OBSERVER);
			for (int i = 0; i < 9 - free; i++)
			{
				final var member = i == 0 ? leader : MemberRef.real(3000 + i);
				final var melee = new MemberCapability("combat.melee_damage", "sword", 1, 0, 0, "SELF", true, true, true, "ready", 1, "fixture");
				final var heal = new MemberCapability("combat.heal", "heal", 1, 1217, 1, "PARTY", true, true, true, "ready", 1, "fixture");
				members.add(new MemberSnapshot(member, 1, 0, 0, 0, 0, 100, 100, 100, false, false, false, false, 0, List.of(), List.of(healer && (i == 1) ? heal : melee), "A".repeat(64)));
			}
			return new PartySpeechFacts.Listing(group, leader, 9, !listed ? "" : free >= 2 ? "каты + хил и дд" : "каты + хил", members, minute - (stale ? 3 : 1));
		}

		Scene(long profile)
		{
			owner = profile;
			final var traits = new java.util.TreeMap<Integer, Integer>(java.util.Map.of(1, 3000, 2, 3000, 3, 3000, 4, 3000, 5, 3000, 6, 3000));
			final int voice = (int) ((profile - 1) % 4);
			if (voice != 0) { traits.put(voice == 1 ? 3 : voice == 2 ? 6 : 5, 7000); }
			final var trusted = new RelationshipRecord(SubjectRef.character(101), List.of(2000, 1500, 0, 0, 1200, 0, 0, 0, 0, 0, 0), java.util.Collections.nCopies(5, 0), 1000, 1000);
			final var hostile = new RelationshipRecord(SubjectRef.character(101), List.of(0, 0, 0, 4000, 0, 0, 0, 0, 0, 0, 0), java.util.Collections.nCopies(5, 0), 1000, 1000);
			memory.seed(profile, 0, new SocialState(SOCIAL.hash(), OBSERVER, 1000, traits, profile == 99 ? List.of(hostile) : profile % 5 == 0 ? List.of(trusted) : List.of(), List.of()));
			check(lease != null && social.start() && semantic.start(), "services");
			final var human = new PhantomHumanizedConversationService(HUMAN, new PhantomPersonalConversationStore(new Personal()), social,
				new PhantomHumanizedConversationService.Settings(true, Register.CASUAL, ProfanityMode.NONE, Variation.HIGH, false));
			conversation = new PhantomConversationService(CATALOG, this, this, semantic, social, plans::add, PhantomIdentityLeaseRegistry.getInstance(), CHAT, PhantomClanDirectiveIngressPort.noop(), human);
			if (pack != null) { conversation.installPartySpeech(new PartySpeechDialogue(pack, ROLES, this::listing)); }
			check(conversation.start(), "conversation start");
		}

		ConversationResponsePlan say(String text, int who, ChatType channel)
		{
			plans.clear();
			pending = null;
			try (var dispatch = CHAT.openClientDispatch(who, "Анна", channel, channel == ChatType.WHISPER ? "Тихон" : "", text, minute++ * 60000))
			{
				final var descriptor = CHAT.captureClientPacket(who, channel, text);
				last = descriptor;
				CHAT.publishDelivered(descriptor, who, channel, text, OBSERVER, "Тихон");
			}
			for (int pulse = 0; pulse < 32; pulse++)
			{
				conversation.onPulse();
			}
			check(plans.size() <= 1 && stored != null && conversation.snapshot().failures() == 0, text + " " + conversation.snapshot());
			if (!delay && (pending != null) && (pending.proposalKey() == null))
			{
				final var sent = deliver();
				check(fail || sent.expectedCounterpartDelivered(), "unexpected delivery rejection " + text);
			}
			return plans.isEmpty() ? null : plans.getFirst();
		}

		OutboundResult deliver()
		{
			return PhantomConversationExecutionService.dispatchChecked(conversation, owner,
				pending.withOutbound(OutboundState.DISPATCHING, pending.reasonKey(), minute - 1), minute - 1, (profile, entry) ->
				{
					check(profile == owner && entry.counterpart().equals(new PhantomDomainRef("character.object", Integer.toString(last.speakerObjectId()))), "peer");
					deliveries++;
					return fail ? new OutboundResult(ResultStatus.UNCERTAIN, 1, false) : new OutboundResult(ResultStatus.COMPLETED, 1, true);
				});
		}

		ConversationResponsePlan ask(String input) { return say(input, 101, ChatType.WHISPER); }

		@Override public OptionalLong profileIdForObject(int id) { return id == OBSERVER ? OptionalLong.of(owner) : OptionalLong.empty(); }

		@Override
		public Optional<PhantomConversationService.ContextSnapshot> snapshot(long profile, DeliveredObservation observation, String previous, List<SlotValue> slots)
		{
			final var speaker = new PhantomDomainRef("character.object", Integer.toString(observation.speakerObjectId()));
			final var person = new PlayerReference(speaker, observation.speakerName());
			final var leader = new PlayerReference(new PhantomDomainRef("profile", Long.toString(owner)), "Тихон");
			final var input = new InputContext(person, observation.channel() == ChatType.WHISPER ? InputChannel.PRIVATE : InputChannel.PARTY,
				leader, List.of(leader), List.of(person), List.of(person), null, null, null, previous, slots);
			return Optional.of(new PhantomConversationService.ContextSnapshot(profile, "Тихон", speaker, speaker, owner, input));
		}

		@Override public Optional<StoredState> load(long profile) { return Optional.ofNullable(stored); }
		@Override public boolean executionEnabled() { return true; }

		@Override
		public StoredState save(long profile, long version, ConversationState state)
		{
			check(profile == owner && version == (stored == null ? -1 : stored.rowVersion()), "CAS");
			final var codec = new PhantomConversationStateCodec();
			stored = new StoredState(profile, version + 1, codec.decode(codec.encode(state)));
			return stored;
		}

		@Override
		public HandoffResult handoff(long profile, long version, ConversationState state, ExecutionEntry entry)
		{
			final var codec = new PhantomConversationExecutionCodec(EXEC);
			final var encoded = codec.encode(ExecutionState.empty(EXEC.hash(), minute).add(entry));
			final var execution = codec.decode(encoded);
			pending = execution.entry(entry.planId());
			check(entry.equals(pending), "execution codec");
			return new HandoffResult(HandoffStatus.SAVED, save(profile, version, state), new StoredExecution(profile, version + 1, execution));
		}

		@Override
		public void close()
		{
			conversation.beginStop();
			social.beginStop();
			semantic.beginStop();
			check(conversation.finishStop() && social.finishStop() && semantic.finishStop(), "drain");
			lease.close();
		}
	}

	private static final class Personal implements PhantomPersonalConversationStore.PersistencePort
	{
		PhantomPersonalConversationStore.StoredState state;
		@Override public Optional<PhantomPersonalConversationStore.StoredState> load(long profile) { return Optional.ofNullable(state); }

		@Override
		public PhantomPersonalConversationStore.StoredState save(long profile, long version, PhantomPersonalConversationStore.PersonalState next)
		{
			state = new PhantomPersonalConversationStore.StoredState(profile, version + 1, next);
			return state;
		}
	}
}
