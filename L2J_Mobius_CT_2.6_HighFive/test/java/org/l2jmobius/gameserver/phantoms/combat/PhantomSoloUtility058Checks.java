package org.l2jmobius.gameserver.phantoms.combat;

/** Focused controls for effect attribution before a proof can qualify an opening. */
public final class PhantomSoloUtility058Checks
{
	private PhantomSoloUtility058Checks() { }

	public static void main(String[] args) throws Exception
	{
		require(PhantomSoloUtility058.restored(79.25, 100, 80) == 20.75, "overheal was credited");
		require(PhantomSoloUtility058.restored(100, 100, 80) == 0, "full health was credited");
		require(PhantomSoloUtility058.restored(0, 100, 80) == 0, "a dead actor was healed");
		require(PhantomSoloUtility058.drainOffer(13.75, 90, .2) == 2.6, "drain exceeded available integer HP");
		require(PhantomSoloUtility058.drainOffer(13.75, 0, .2) == 0, "missed damage restored HP");
		require(PhantomSoloUtility058.drainOffer(0, 90, .2) == 0, "drain credited a dead target");
		require(!PhantomSoloUtility058.blocksAttack(PhantomSoloUtility058.Support.ROOT, true, false), "root stopped close melee");
		require(!PhantomSoloUtility058.blocksAttack(PhantomSoloUtility058.Support.ROOT, false, true), "root stopped a ranged attack");
		require(PhantomSoloUtility058.blocksAttack(PhantomSoloUtility058.Support.ROOT, false, false), "root let a melee NPC approach");
		require(PhantomSoloUtility058.blocksAttack(PhantomSoloUtility058.Support.DAMAGE_STUN, true, true), "stun allowed a hostile action");
		checkWitnessCategory();
		checkFirstPublication();
		System.out.println("PHANTOM_SOLO_UTILITY_058_EFFECTS_OK");
	}

	private static void checkFirstPublication() throws Exception
	{
		final var keys = java.security.KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
		final var encoder = java.util.Base64.getUrlEncoder().withoutPadding();
		final String publicKey = encoder.encodeToString(keys.getPublic().getEncoded());
		final String original = "publication with the verified outcome and index\n";
		final var signer = java.security.Signature.getInstance("Ed25519");
		signer.initSign(keys.getPrivate());
		signer.update(original.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		final String signature = encoder.encodeToString(signer.sign()) + "\n";
		PhantomUtilityCourse058.verifySignature(publicKey, original, signature);
		try
		{
			PhantomUtilityCourse058.verifySignature(publicKey, "different outcome and index\n", signature);
			throw new AssertionError("first publication accepted a substituted outcome");
		}
		catch (java.io.IOException invalid) { require(invalid.getMessage().contains("UTILITY_SIGNATURE"), "unrelated signature refusal"); }
	}

	private static void checkWitnessCategory() throws java.io.IOException
	{
		final var prefix = new PhantomUtilityCourse058.Prefix(10, 7, 4, 20002);
		final var basic = new PhantomUtilityCourse058.Opening(0, 0, PhantomSoloUtility058.Support.DIRECT_DAMAGE);
		final var heal = new PhantomUtilityCourse058.Opening(1216, 1, PhantomSoloUtility058.Support.HEAL);
		final var cell = new PhantomUtilityCourse058.Cell(prefix, "0".repeat(64), "10/7/4", java.util.List.of(basic, heal));
		final byte[] facts = new byte[32];
		for (int row = 0; row < facts.length; row += 2)
		{
			facts[row] = 65;
			facts[row + 1] = 66;
		}
		final var paired = new PhantomCombatPairedEvidence.Pair(16, 16, 16, 0, 16, 0, 0, 0, 0, false);
		final var evidence = new PhantomUtilityCourse058.Proof(16, "PREFERRED", 1, facts, paired.encode());
		require(heal.equals(PhantomUtilityCourse058.qualified(cell, PhantomUtilityCourse058.proof(evidence.encode(), cell))), "lawful heal proof was refused");
		facts[1] = 65;
		try
		{
			PhantomUtilityCourse058.proof(evidence.encode(), cell);
			throw new AssertionError("healing accepted a damage-only witness");
		}
		catch (java.io.IOException invalid) { require(invalid.getMessage().contains("UTILITY_WITNESS_CATEGORY"), "unrelated proof refusal"); }
	}

	private static void require(boolean condition, String reason)
	{
		if (!condition) { throw new AssertionError(reason); }
	}
}
