/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.gameserver.phantoms.conversation;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongFunction;

import org.l2jmobius.gameserver.phantoms.conversation.PartySpeechPack.Act;
import org.l2jmobius.gameserver.phantoms.conversation.PartySpeechPack.Role;
import org.l2jmobius.gameserver.phantoms.conversation.PhantomConversationExecutionModel.ExecutionEntry;
import org.l2jmobius.gameserver.phantoms.conversation.PhantomConversationModel.ConversationEvidence;
import org.l2jmobius.gameserver.phantoms.conversation.PhantomConversationModel.ConversationResponsePlan;
import org.l2jmobius.gameserver.phantoms.conversation.PhantomConversationModel.ConversationSession;
import org.l2jmobius.gameserver.phantoms.conversation.PhantomConversationModel.ConversationSubject;
import org.l2jmobius.gameserver.phantoms.conversation.humanized.PhantomHumanizedCatalog.RelationshipBand;
import org.l2jmobius.gameserver.phantoms.conversation.humanized.PhantomHumanizedConversationService;
import org.l2jmobius.gameserver.phantoms.conversation.humanized.PhantomHumanizedConversationService.Request;
import org.l2jmobius.gameserver.phantoms.decision.PhantomDomainRef;
import org.l2jmobius.gameserver.phantoms.party.PhantomPartyRoleMatcher;
import org.l2jmobius.gameserver.phantoms.semantic.understanding.PhantomSemanticModel.NormalizedText;
import org.l2jmobius.gameserver.phantoms.semantic.understanding.PhantomSemanticModel.Token;
import org.l2jmobius.gameserver.phantoms.semantic.understanding.PhantomSemanticModel.TokenKind;

public final class PartySpeechDialogue
{
	private enum Kind { JOIN, SELF, OTHER, NEGATED, QUESTION, UNCERTAIN }
	private record Claim(Kind kind, Role role) { }
	record Reply(ConversationSession session, ConversationResponsePlan plan) { }

	/** Lives only in Conversation's bounded owner/channel/peer cache. A recovered execution has no permission to send. */
	public static final class Turn
	{
		private final String _generation;
		private final PartySpeechFacts _facts;
		private final Act _act;
		private final String _form;
		private final String _clause;
		private final String _planId;
		private final String _textHash;
		private final AtomicBoolean _claimed = new AtomicBoolean();
		private volatile boolean _delivered;

		private Turn(String generation, PartySpeechFacts facts, Act act, PartySpeechPack.Line line, ConversationResponsePlan plan)
		{
			_generation = generation;
			_facts = facts;
			_act = act;
			_form = line.form();
			_clause = line.clause();
			_planId = ExecutionEntry.prepared(plan).planId();
			_textHash = PhantomConversationModel.sha256(plan.renderedText());
		}

		void confirm() { _delivered = true; }

		private boolean pending()
		{
			return _delivered && ((_act == Act.ASK) || (_act == Act.SPOTS) || (_act == Act.DOUBT) || (_act == Act.CLARIFY));
		}
	}

	private final PartySpeechPack _pack;
	private final PhantomPartyRoleMatcher _roles;
	private final LongFunction<PartySpeechFacts.Listing> _listings;

	public PartySpeechDialogue(PartySpeechPack pack, PhantomPartyRoleMatcher roles, LongFunction<PartySpeechFacts.Listing> listings)
	{
		_pack = pack;
		_roles = roles;
		_listings = listings;
	}

	private PartySpeechFacts facts(long profile, long minute)
	{
		try { return PartySpeechFacts.evaluate(profile, _listings.apply(profile), _roles, minute); }
		catch (RuntimeException stale) { return PartySpeechFacts.UNKNOWN; }
	}

	Turn claim(long profile, ConversationSession session, ExecutionEntry entry, long now)
	{
		final Turn turn = session == null ? null : session.speech();
		if ((turn == null) || !turn._planId.equals(entry.planId()) || !turn._textHash.equals(PhantomConversationModel.sha256(entry.text())) || !turn._generation.equals(_pack.hash())
			|| (now < session.lastObservedMinute()) || (now > session.lastObservedMinute() + 1)
			|| !turn._facts.equals(facts(profile, now)) || !turn._claimed.compareAndSet(false, true)) { return null; }
		return turn;
	}

	Reply plan(Request request, PhantomDomainRef peer, NormalizedText normalized, PhantomHumanizedConversationService human,
		ConversationSession previous, long dispatchId, long cooldown, boolean suppressed)
	{
		if (normalized == null) { return null; }
		final Turn prior = (previous == null) || (request.nowMinute() < previous.lastObservedMinute())
			|| (request.nowMinute() >= previous.lastObservedMinute() + 5) ? null : previous.speech();
		final boolean continuing = (prior != null) && prior.pending() && prior._generation.equals(_pack.hash());
		final Claim claim = parse(normalized, continuing, request.text().contains("?"));
		if (claim == null) { return null; }
		final var style = human.speechStyle(request).orElse(null);
		if (suppressed || (style == null) || (style.band() == RelationshipBand.HOSTILE)) { return new Reply(null, null); }
		final var facts = facts(request.ownerProfileId(), request.nowMinute());
		if ((claim.kind() != Kind.JOIN) && (!continuing || !prior._facts.group().equals(facts.group()))) { return new Reply(null, null); }
		final Act act = decide(facts, claim);
		final boolean familiar = (style.band() == RelationshipBand.FAMILIAR) || (style.band() == RelationshipBand.TRUSTED);
		final boolean recent = (prior != null) && prior._delivered && prior._facts.group().equals(facts.group());
		final Role need = facts.wanted().size() == 1 ? facts.wanted().iterator().next() : null;
		final var line = _pack.render(act, need, facts.free(), style.voice(), familiar, request.observationHash().hashCode(),
			recent && (prior._act == act) ? prior._form : "", recent ? prior._clause : "").orElse(null);
		if (line == null) { return new Reply(null, null); }
		final String hash = PhantomConversationModel.sha256(_pack.hash() + "|" + facts.evidence() + "|" + claim + "|" + act + "|" + line.form() + "|" + line.clause());
		final String executionStyle = PhantomHumanizedConversationService.executionStyle(style.band());
		final List<ConversationEvidence> evidence = List.of(new ConversationEvidence("speech.generation", _pack.hash()),
			new ConversationEvidence("speech.act", act.name()), new ConversationEvidence("speech.claim", claim.kind().name() + (claim.role() == null ? "" : "." + claim.role())),
			new ConversationEvidence("speech.parts", line.form() + (line.clause().isEmpty() ? "" : "+" + line.clause())), new ConversationEvidence("speech.attempts", Integer.toString(line.examined())),
			new ConversationEvidence("speech.voice", style.voice() + "." + style.band()), new ConversationEvidence("speech.roster", facts.evidence()));
		final var plan = new ConversationResponsePlan(request.ownerProfileId(), dispatchId, request.observationHash(), request.channel(),
			new ConversationSubject(peer), hash, "social.reply", executionStyle, line.text(), null, cooldown, evidence);
		final var session = new ConversationSession(request.channel(), peer, request.nowMinute(), cooldown, null, List.of(), null,
			PhantomConversationModel.sha256(act.name()), PhantomConversationModel.sha256(executionStyle), "", new Turn(_pack.hash(), facts, act, line, plan));
		return new Reply(session, plan);
	}

	private static Act decide(PartySpeechFacts facts, Claim claim)
	{
		if (facts.free() < 0) { return Act.UNKNOWN; }
		if (facts.free() == 0) { return Act.FULL; }
		return switch (claim.kind())
		{
			case JOIN, QUESTION -> facts.wanted().size() == 1 ? Act.ASK : Act.SPOTS;
			case SELF -> facts.wanted().contains(claim.role()) ? Act.FIT : facts.wanted().size() == 1 ? Act.REFUSE : Act.CLARIFY;
			case UNCERTAIN -> Act.DOUBT;
			case OTHER, NEGATED -> Act.CLARIFY;
		};
	}

	private static boolean has(List<String> words, String... keys)
	{
		for (String key : keys) { if (words.contains(key)) { return true; } }
		return false;
	}

	private Claim parse(NormalizedText normalized, boolean pending, boolean question)
	{
		final var tokens = normalized.tokens().stream().filter(t -> t.kind() != TokenKind.PUNCTUATION).toList();
		final var words = tokens.stream().map(Token::value).toList();
		if (words.isEmpty() || has(words, "продам", "куплю", "баф", "бафни", "отмена", "передумал")) { return null; }
		if (has(words, "каты", "катах", "катакомбы", "катакомбах"))
		{
			if (has(words, "нам", "нами", "тебя", "зову", "приглашаю", "возьму", "возьмем", "берем", "друга", "другу", "его", "неа")
				|| (words.contains("не") && !words.contains("фул"))) { return null; }
			final boolean seek = has(words, "возьмете", "возьмешь", "берете", "берешь", "примете", "примешь", "возьмите", "пустите")
				|| (has(words, "можно", "попасть", "место", "местечко", "окошко", "фул", "слот", "места") && (question || has(words, "вами", "вам", "вас", "мне")));
			if (!seek) { return null; }
			return new Claim(Kind.JOIN, null);
		}
		if (!pending || (tokens.size() > 12)) { return null; }
		Role stated = null;
		boolean negated = false;
		for (int i = 0; i < tokens.size(); i++)
		{
			final Token token = tokens.get(i);
			Role role = _pack.role(token.value());
			if (role == null) { role = _pack.role(token.canonicalValue()); }
			if (role == null) { continue; }
			if (has(words, "друг", "друга", "он", "она", "наш", "мой", "брат", "него", "меня", "пати", "подруга", "клан")) { return new Claim(Kind.OTHER, null); }
			if (question || has(words, "нужен", "нужны", "нужна", "надо", "ищете")) { return new Claim(Kind.QUESTION, null); }
			if (has(words, "хотя", "могу", "может", "наверное", "вроде", "если", "или", "зайти", "зайду", "был", "буду", "думаю")) { return new Claim(Kind.UNCERTAIN, null); }
			if ((i > 0) && words.get(i - 1).equals("не")) { negated = true; continue; }
			if ((i >= 2) && words.get(i - 2).equals("не") && words.get(i - 1).equals("я") && !normalized.value().contains(",")) { return new Claim(Kind.NEGATED, null); }
			if ((tokens.size() == 1) || ((i > 0) && words.get(i - 1).equals("я")))
			{
				if ((stated != null) && (stated != role) && !has(words, "точнее", "нет", "ой")) { return new Claim(Kind.UNCERTAIN, null); }
				stated = role;
			}
		}
		if (stated != null) { return new Claim(Kind.SELF, stated); }
		return negated ? new Claim(Kind.NEGATED, null) : null;
	}
}
