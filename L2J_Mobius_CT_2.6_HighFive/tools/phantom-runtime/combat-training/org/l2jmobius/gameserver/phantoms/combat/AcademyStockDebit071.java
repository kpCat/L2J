package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.model.actor.AcademyEffectTrace.Atom;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign.Result;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.l2jmobius.gameserver.phantoms.combat.AcademyObjectivePlan.Objective;
import org.w3c.dom.Element;

/** Conditional stock dependency for a successful, private Player cast's stackable reagent debit. */
public final class AcademyStockDebit071
{
	private static final String MANIFEST_069 = "f75a1c96ad067f46f11d073d607067472c6c13562446ee46d9693ba191268a3b";
	private static final String TERMINAL_069 = "1ea8a26e6e975932ec434c6973fb40ca71f89b5bf060b813c091d6ec2426ef7c";
	private static final String SCHEMA = "ACADEMY_071_CAST_ITEM_DEBIT/2";
	static final String EXACT = "STOCK_EXACT";
	private static final String NATIVE_DEBIT = "\tINTRINSIC\tCast\tDEBIT\tITEM_COST_";
	private record Rank(int skill, int rank) { }
	private record Debit(int item, int count) { }
	private record Rule(Debit debit, String pin) { }
	private record Proof(Rank rank, Debit debit, String receipt, int observations)
	{
		Proof additionalObservation() { return new Proof(rank, debit, receipt, observations + 1); }
	}
	private record Audit(AcademyCampaign.Manifest source, Map<String, Proof> proofs, int fit, int attested, int ranks) { }

	static final class Rules
	{
		static final Rules NONE = new Rules(Map.of());
		private final Map<Rank, Rule> rules;

		private Rules(Map<Rank, Rule> rules) { this.rules = Map.copyOf(rules); }

		String proof(Objective objective, Result result, String component, double amount)
		{
			if (!objective.component() || !objective.single() || !objective.linkedSource().isEmpty()
				|| !objective.blindFixturePin().isEmpty() || !result.outcome().equals("MEASURED") || result.opening() == null) { return ""; }
			final var rank = new Rank(objective.first(), objective.firstRank());
			final var rule = rules.get(rank);
			if (rule == null || amount != -rule.debit().count()
				|| !component.equals(result.opening().relation() + "!-1:INTRINSIC:Cast:DEBIT:ITEM_COST_" + rule.debit().item() + ":OWNER")) { return ""; }
			final var debits = directDebits(result, rank);
			return debits.size() == 1 && matchesDebit(debits.getFirst(), rule.debit()) ? rule.pin() : "";
		}
	}

	static Rules auditedRules(Path stock, Path course) throws Exception
	{
		final var audit = audit(stock, course);
		final var rules = new HashMap<Rank, Rule>();
		new TreeMap<>(audit.proofs()).values().forEach(proof -> rules.computeIfAbsent(proof.rank(), rank ->
			new Rule(proof.debit(), digest(SCHEMA + "\n" + audit.source().engine() + "\n" + audit.source().stockPin() + "\n" + TERMINAL_069
				+ "\n" + rank.skill() + ":" + rank.rank() + "\n" + proof.debit().item() + ":" + proof.debit().count() + "\n" + proof.receipt() + "\n"))));
		return new Rules(rules);
	}

	public static void main(String[] args) throws Exception
	{
		if (args.length != 2) { throw new IllegalArgumentException("Usage: AcademyStockDebit071 <pinned stock> <course069>"); }
		final Path stock = AcademyCampaign.plain(Path.of(args[0]));
		final var audit = audit(stock, Path.of(args[1]));
		new TreeMap<>(audit.proofs()).forEach((driver, proof) -> System.out.printf("%s driver=%s skill=%d:%d item=%d count=%d receipt=%s observations=%d engine=%s stock=%s%n",
			SCHEMA, driver, proof.rank().skill(), proof.rank().rank(), proof.debit().item(), proof.debit().count(), proof.receipt(),
			proof.observations(), audit.source().engine(), audit.source().stockPin()));
		System.out.printf("ACADEMY_071_DEBIT_SUMMARY terminal=%s fitJobs=%d attested=%d contexts=%d ranks=%d%n",
			TERMINAL_069, audit.fit(), audit.attested(), audit.proofs().size(), audit.ranks());
		checkBoundary(stock);
	}

	private static Audit audit(Path stockPath, Path coursePath) throws Exception
	{
		final Path stock = AcademyCampaign.plain(stockPath);
		final Path course = AcademyCampaign.plain(coursePath);
		final String manifest = read(course.resolve("manifest.tsv"), AcademyCampaign.MANIFEST_LIMIT);
		if (!digest(manifest).equals(MANIFEST_069)) { throw new IOException("ACADEMY_071_DEBIT_COURSE_PIN"); }
		final var source = AcademyCampaign.Manifest.parse(manifest);
		if (!source.engine().equals(AcademyKnowledge.enginePin()) || !source.stockPin().equals(AcademyKnowledge.stockPin(stock, true)))
		{ throw new IOException("ACADEMY_071_DEBIT_STOCK_PIN"); }

		final var ledger = new CombatTrainingCourseLedger(course, MANIFEST_069, source.limits().episodes(), false);
		if (!TERMINAL_069.equals(ledger.proof()) || ledger.active() != null)
		{ throw new IOException("ACADEMY_071_DEBIT_TERMINAL_PIN"); }
		final var dependencies = new HashMap<Rank, Debit>();
		final var proofs = new TreeMap<String, Proof>();
		int fit = 0, attested = 0;
		for (int index = 0; index < ledger.cursor(); index++)
		{
			final String[] frame = ledger.closed().get(index).split("\n", -1);
			if (frame.length != 3 || !frame[1].matches("[a-f0-9]{64}")) { throw new IOException("ACADEMY_071_DEBIT_LEDGER_PAYLOAD"); }
			final String[] jobFields = frame[0].split("\t", -1);
			// The phase and holdout bit come from the sealed ledger before any receipt is opened.
			if (jobFields.length < 15 || !jobFields[13].equals("FIT") || !jobFields[12].equals("false")) { continue; }
			fit++;
			if (!jobFields[14].startsWith("n")) { continue; }
			final String number = String.format(Locale.ROOT, "%05d", index);
			final String result = read(course.resolve("receipts").resolve(number + ".tsv"), AcademyCampaign.RESULT_LIMIT);
			if (!result.contains(NATIVE_DEBIT)) { continue; }
			final String resultPin = digest(result);
			final String request = read(course.resolve("receipts").resolve(number + ".request"), Job.REQUEST_LIMIT);
			final var job = Job.decode(frame[0]);
			if (!request.equals(MANIFEST_069 + "\n" + frame[0] + "\n") || job.index() != index || !frame[1].equals(resultPin)
				|| job.phase() != AcademyObjectivePlan.Phase.FIT || job.recipe().holdout())
			{ throw new IOException("ACADEMY_071_DEBIT_RECEIPT_BINDING " + number); }
			final var witness = AcademyCampaignWorker.decode(result, MANIFEST_069, job);
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			if (!objective.component() || !objective.linkedSource().isEmpty() || !witness.outcome().equals("MEASURED")) { continue; }
			final var rank = new Rank(objective.first(), objective.firstRank());
			final var debits = directDebits(witness, rank);
			if (debits.size() != 1) { continue; }
			final var observed = debits.getFirst();
			if (!dependencies.containsKey(rank)) { dependencies.put(rank, dependency(stock, rank.skill(), rank.rank())); }
			final var debit = dependencies.get(rank);
			if (!matchesDebit(observed, debit))
			{ throw new IOException("ACADEMY_071_DEBIT_PARITY " + number); }
			final String driver = AcademyProgram070.driver(job.objectiveId());
			proofs.compute(driver, (id, before) -> before == null ? new Proof(rank, debit, resultPin, 1) : before.additionalObservation());
			attested++;
		}
		if (proofs.isEmpty()) { throw new IOException("ACADEMY_071_DEBIT_NO_EVIDENCE"); }
		return new Audit(source, Map.copyOf(proofs), fit, attested, dependencies.size());
	}

	private static List<Atom> directDebits(Result witness, Rank rank)
	{
		return witness.atoms().stream().filter(atom -> atom.scope().equals("INTRINSIC") && atom.ordinal() == -1
			&& atom.handler().equals("Cast") && atom.phase().equals("DEBIT") && atom.operation().startsWith("ITEM_COST_")
			&& atom.sourceId() == atom.ownerId() && atom.targetId() == atom.ownerId()
			&& atom.skillId() == rank.skill() && atom.rank() == rank.rank()).toList();
	}

	private static boolean matchesDebit(Atom observed, Debit debit)
	{
		return observed.operation().equals("ITEM_COST_" + debit.item()) && observed.before() >= debit.count()
			&& observed.after() >= 0 && observed.before() - observed.after() == debit.count();
	}

	private static Debit dependency(Path stock, int skillId, int rank) throws Exception
	{
		final Element skill = definition(stock, "skills", "skill", skillId);
		final int levels = positive(skill.getAttribute("levels"), "levels");
		if (rank < 1 || rank > 99 || rank > levels) { throw new IOException("ACADEMY_071_DEBIT_RANK"); }
		final int item = property(skill, "itemConsumeId", rank, levels), count = property(skill, "itemConsumeCount", rank, levels);
		if (item == Inventory.ADENA_ID) { throw new IOException("ACADEMY_071_DEBIT_ADENA_ROUTE"); }
		final Element reagent = definition(stock, "items", "item", item);
		final var settings = reagent.getElementsByTagName("set");
		for (int i = 0; i < settings.getLength(); i++)
		{
			final var setting = (Element) settings.item(i);
			if (setting.getParentNode() == reagent && setting.getAttribute("name").equals("is_stackable") && setting.getAttribute("val").equals("true"))
			{ return new Debit(item, count); }
		}
		throw new IOException("ACADEMY_071_DEBIT_STACKABILITY");
	}

	private static int property(Element skill, String name, int rank, int levels) throws IOException
	{
		Element property = null;
		for (var node = skill.getFirstChild(); node != null; node = node.getNextSibling())
		{
			if (!(node instanceof Element child)) { continue; }
			if (child.getTagName().equalsIgnoreCase("set") && child.getAttribute("name").equalsIgnoreCase(name))
			{ throw new IOException("ACADEMY_071_DEBIT_SET_OVERRIDE " + name); }
			if (!child.getTagName().equalsIgnoreCase(name)) { continue; }
			if (property != null || !child.getTagName().equals(name) || child.hasAttributes())
			{ throw new IOException("ACADEMY_071_DEBIT_PROPERTY " + name); }
			property = child;
		}
		if (property == null) { throw new IOException("ACADEMY_071_DEBIT_PROPERTY " + name); }
		final String value = text(property);
		if (!value.startsWith("#")) { return positive(value, name); }
		String[] table = null;
		for (var node = skill.getFirstChild(); node != null; node = node.getNextSibling())
		{
			if (!(node instanceof Element entry) || !entry.getTagName().equalsIgnoreCase("table") || !entry.getAttribute("name").equals(value)) { continue; }
			if (table != null) { throw new IOException("ACADEMY_071_DEBIT_TABLE_DUPLICATE " + name); }
			table = text(entry).split("\\s+");
		}
		if (table == null || table.length != levels) { throw new IOException("ACADEMY_071_DEBIT_TABLE_LENGTH " + name); }
		return positive(table[rank - 1], name);
	}

	private static String text(Element node) throws IOException
	{
		final var child = node.getFirstChild();
		if (child == null || child.getNodeType() != org.w3c.dom.Node.TEXT_NODE || child.getNextSibling() != null)
		{ throw new IOException("ACADEMY_071_DEBIT_TEXT " + node.getTagName()); }
		return child.getNodeValue().strip();
	}

	private static int positive(String value, String name) throws IOException
	{
		if (!value.matches("[1-9][0-9]{0,8}")) { throw new IOException("ACADEMY_071_DEBIT_INTEGER " + name); }
		return Integer.parseInt(value);
	}

	private static void checkBoundary(Path stock) throws Exception
	{
		if (dependency(stock, 10, 1).equals(dependency(stock, 10, 2)))
		{ throw new IOException("ACADEMY_071_DEBIT_RANKS_COLLAPSED"); }
		try { dependency(stock, 1419, 2); }
		catch (IOException expected)
		{
			if (!expected.getMessage().equals("ACADEMY_071_DEBIT_RANK")) { throw expected; }
			System.out.println("ACADEMY_071_DEBIT_RANK_REFUSED skill=1419:2");
			return;
		}
		throw new AssertionError("An undefined rank was accepted");
	}

	private static Element definition(Path stock, String folder, String tag, int id) throws Exception
	{
		final int start = id / 100 * 100;
		final String file = String.format(Locale.ROOT, "%05d-%05d.xml", start, start + 99);
		final Path path = AcademyCampaign.plain(stock.resolve("data/stats").resolve(folder).resolve(file));
		final var factory = DocumentBuilderFactory.newInstance();
		factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
		factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
		factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
		final var nodes = factory.newDocumentBuilder().parse(path.toFile()).getDocumentElement().getElementsByTagName(tag);
		Element definition = null;
		for (int i = 0; i < nodes.getLength(); i++)
		{
			final var entry = (Element) nodes.item(i);
			if (entry.getParentNode() == entry.getOwnerDocument().getDocumentElement() && entry.getAttribute("id").equals(Integer.toString(id)))
			{
				if (definition != null) { throw new IOException("ACADEMY_071_DEBIT_DEFINITION_DUPLICATE " + id); }
				definition = entry;
			}
		}
		if (definition == null) { throw new IOException("ACADEMY_071_DEBIT_DEFINITION " + id); }
		return definition;
	}

	private AcademyStockDebit071() { }
}
