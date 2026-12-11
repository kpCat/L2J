package org.l2jmobius.gameserver.phantoms.combat;

import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatTrainingCampaign.read;
import static org.l2jmobius.gameserver.phantoms.combat.PhantomCombatScenarioGenerator.digest;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.l2jmobius.gameserver.model.itemcontainer.Inventory;
import org.l2jmobius.gameserver.phantoms.combat.AcademyCampaignPlan.Job;
import org.w3c.dom.Element;

/** Conditional stock dependency for a successful, private Player cast's stackable reagent debit. */
public final class AcademyStockDebit071
{
	private static final String MANIFEST_069 = "f75a1c96ad067f46f11d073d607067472c6c13562446ee46d9693ba191268a3b";
	private static final String SCHEMA = "ACADEMY_071_CAST_ITEM_DEBIT/1";
	private record Debit(int item, int count) { }

	public static void main(String[] args) throws Exception
	{
		if (args.length != 2) { throw new IllegalArgumentException("Usage: AcademyStockDebit071 <pinned stock> <course069>"); }
		final Path stock = AcademyCampaign.plain(Path.of(args[0]));
		final Path course = AcademyCampaign.plain(Path.of(args[1]));
		final String manifest = read(course.resolve("manifest.tsv"), AcademyCampaign.MANIFEST_LIMIT);
		if (!digest(manifest).equals(MANIFEST_069)) { throw new IOException("ACADEMY_071_DEBIT_COURSE_PIN"); }
		final var source = AcademyCampaign.Manifest.parse(manifest);
		if (!source.engine().equals(AcademyKnowledge.enginePin()) || !source.stockPin().equals(AcademyKnowledge.stockPin(stock, true)))
		{ throw new IOException("ACADEMY_071_DEBIT_STOCK_PIN"); }

		for (String number : List.of("00042", "01083"))
		{
			final String result = read(course.resolve("receipts").resolve(number + ".tsv"), AcademyCampaign.RESULT_LIMIT);
			final String request = read(course.resolve("receipts").resolve(number + ".request"), Job.REQUEST_LIMIT);
			final var job = Job.decode(request.lines().skip(1).findFirst().orElseThrow());
			final var segment = CombatTrainingCourseLedger.checked(read(course.resolve("segments").resolve(number + ".tsv"), Job.REQUEST_LIMIT + 512)).lines().toList();
			if (!result.startsWith(request) || !number.equals(String.format(Locale.ROOT, "%05d", job.index()))
				|| segment.size() != 3 || !segment.get(1).equals(job.encode()) || !segment.get(2).equals(digest(result))
				|| job.phase() != AcademyObjectivePlan.Phase.FIT || job.recipe().holdout())
			{ throw new IOException("ACADEMY_071_DEBIT_RECEIPT_BINDING " + number); }
			final var witness = AcademyCampaignWorker.decode(result, MANIFEST_069, job);
			final var objective = AcademyObjectivePlan.decode(job.objectiveId());
			final var debit = dependency(stock, objective.first(), objective.firstRank());
			final var debits = witness.atoms().stream().filter(atom -> atom.handler().equals("Cast") && atom.phase().equals("DEBIT")
				&& atom.operation().startsWith("ITEM_COST_")).toList();
			if (!witness.outcome().equals("MEASURED") || debits.size() != 1 || objective.itemId() != 0 && objective.itemId() != debit.item())
			{ throw new IOException("ACADEMY_071_DEBIT_WITNESS " + number); }
			final var observed = debits.getFirst();
			if (!observed.scope().equals("INTRINSIC") || observed.sourceId() != observed.ownerId() || observed.targetId() != observed.ownerId()
				|| observed.skillId() != objective.first() || observed.rank() != objective.firstRank()
				|| !observed.operation().equals("ITEM_COST_" + debit.item()) || observed.before() < debit.count()
				|| observed.after() < 0 || observed.before() - observed.after() != debit.count())
			{ throw new IOException("ACADEMY_071_DEBIT_PARITY " + number); }
			System.out.printf("%s driver=%s skill=%d:%d item=%d count=%d receipt=%s engine=%s stock=%s%n", SCHEMA,
				AcademyProgram070.driver(job.objectiveId()), objective.first(), objective.firstRank(), debit.item(), debit.count(),
				digest(result), source.engine(), source.stockPin());
		}
		try { dependency(stock, 1419, 2); }
		catch (IOException expected)
		{
			if (!expected.getMessage().equals("ACADEMY_071_DEBIT_RANK")) { throw expected; }
			System.out.println("ACADEMY_071_DEBIT_RANK_REFUSED skill=1419:2");
			return;
		}
		throw new AssertionError("An unproven rank was accepted");
	}

	private static Debit dependency(Path stock, int skillId, int rank) throws Exception
	{
		final Element skill = definition(stock, "skills", "skill", skillId);
		if (rank != 1 || !skill.getAttribute("levels").equals("1")) { throw new IOException("ACADEMY_071_DEBIT_RANK"); }
		final int item = scalar(skill, "itemConsumeId"), count = scalar(skill, "itemConsumeCount");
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

	private static int scalar(Element skill, String name) throws IOException
	{
		final var values = skill.getElementsByTagName(name);
		if (values.getLength() == 1 && values.item(0).getParentNode() == skill && values.item(0).getTextContent().strip().matches("[1-9][0-9]{0,8}"))
		{ return Integer.parseInt(values.item(0).getTextContent().strip()); }
		throw new IOException("ACADEMY_071_DEBIT_SCALAR " + name);
	}

	private static Element definition(Path stock, String folder, String tag, int id) throws Exception
	{
		final int start = id / 100 * 100;
		final String file = String.format(Locale.ROOT, "%05d-%05d.xml", start, start + 99);
		final Path path = AcademyCampaign.plain(stock.resolve("data/stats").resolve(folder).resolve(file));
		final var factory = DocumentBuilderFactory.newInstance();
		factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
		factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
		final var nodes = factory.newDocumentBuilder().parse(path.toFile()).getDocumentElement().getElementsByTagName(tag);
		for (int i = 0; i < nodes.getLength(); i++)
		{
			final var entry = (Element) nodes.item(i);
			if (entry.getParentNode() == entry.getOwnerDocument().getDocumentElement() && entry.getAttribute("id").equals(Integer.toString(id)))
			{ return entry; }
		}
		throw new IOException("ACADEMY_071_DEBIT_DEFINITION " + id);
	}

	private AcademyStockDebit071() { }
}
