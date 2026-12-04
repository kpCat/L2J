# Private functions used by BartzCombatTraining.ps1 under the existing operator lock.
$artifactVersion = 'combat-trainer-artifacts/048/1'
$legacyActiveVersion = 'combat-trainer-active/048/1'
$legacyUpgradeVersion = 'combat-trainer-upgrade/048/1'
$legacyPackageManifestPin = '0947c5ba05207f72b9a26c38f2ccc7261d20078c79e507ecc862d11f5c6c2083'
$pilotActiveVersion = 'combat-trainer-active/049/1'
$pilotUpgradeVersion = 'combat-trainer-upgrade/049/1'
$activeVersion = 'combat-trainer-active/049/2'
$upgradeVersion = 'combat-trainer-upgrade/049/2'
$packageManifestPin = '944862da23e6ebb5604de23da74f09151fa41d74c9c244393d6675667f40eb83'
$expected045Pin = '46e6d54f2d5c7597e93c3ee152e2e491afd61b84a920d832a41c073957ad491b'
$replacementNames = 'PhantomCombatTrainer.jar','TrainerCore.jar'
$offlineHealth = @{ pid=0; epoch=0 }

function Get-TextHash([string]$Text) {
    [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($utf8.GetBytes($Text))).ToLowerInvariant()
}

function Get-StreamHash([IO.Stream]$Stream) {
    [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($Stream)).ToLowerInvariant()
}

function Write-UpgradeText([string]$Path, [string]$Text) {
    $pending = "$Path.pending"
    if (Test-Path -LiteralPath $pending) {
        if (!$Recover) { throw 'TRAINER_UPGRADE_STAGING_REQUIRES_RECOVER' }
        [IO.File]::Delete((Assert-Plain $pending -File))
    }
    $stream = [IO.File]::Open($pending, 'CreateNew', 'Write', 'None')
    try { $stream.Write($utf8.GetBytes($Text)); $stream.Flush($true) } finally { $stream.Dispose() }
    [IO.File]::Move($pending, $Path)
}

function Get-ArtifactManifest($Artifacts) {
    $names = [string[]]$Artifacts.Keys
    [Array]::Sort($names, [StringComparer]::Ordinal)
    $rows = foreach ($name in $names) { "$name`t$($Artifacts[$name])" }
    "$artifactVersion`n" + ($rows -join "`n") + "`n"
}

function Get-ModelClassProof([string]$Path, [string[]]$Families) {
    $jarPath = Assert-Plain $Path -File
    if ((Get-Item -LiteralPath $jarPath).Length -gt 32MB) { throw 'TRAINER_JAR_BOUND' }
    $zip = [IO.Compression.ZipFile]::OpenRead($jarPath)
    try {
        if ($zip.Entries.Count -gt 12000) { throw 'TRAINER_JAR_BOUND' }
        $classes = [Collections.Generic.SortedDictionary[string,string]]::new([StringComparer]::Ordinal)
        foreach ($family in $Families) {
            $pattern = '\A' + [regex]::Escape($family) + '(?:\$[^/]+)?\.class\z'
            foreach ($entry in $zip.Entries) {
                if ($entry.FullName -cnotmatch $pattern) { continue }
                if ($entry.Length -le 0 -or $entry.Length -gt 1MB -or $classes.ContainsKey($entry.FullName)) { throw 'TRAINER_MODEL_CLASS_BOUND' }
                $reader = $entry.Open()
                try { $classes.Add($entry.FullName, (Get-StreamHash $reader)) } finally { $reader.Dispose() }
            }
            if (!$classes.ContainsKey("$family.class")) { throw 'TRAINER_MODEL_CLASS_MISSING' }
        }
        ($classes.GetEnumerator() | ForEach-Object { "$($_.Key)`t$($_.Value)" }) -join "`n"
    } finally { $zip.Dispose() }
}

function Get-CompatibleModelProof($NewSources) {
    $combat = 'org/l2jmobius/gameserver/phantoms/combat/'
    $coreModels = @('PhantomCombatScalarTraining','PhantomCombatLinkedTraining','PhantomCombatScenarioGenerator',
        'PhantomNativeCombatCapability','PhantomCombatLinkedScenarios','PhantomCombatContextCatalog',
        'PhantomCombatStockLoadout','PhantomTacticalCombat' | ForEach-Object { $combat + $_ })
    $coreModels += 'org/l2jmobius/gameserver/model/stats/Formulas','org/l2jmobius/gameserver/phantoms/background/L2jPhantomBackgroundAuthority'
    $helperModels = ($combat + 'CombatTrainingCurriculum'),'org/l2jmobius/gameserver/phantoms/player/StockCombatTrainingCapture'
    $rows = foreach ($name in $replacementNames) {
        $families = if ($name -ceq 'TrainerCore.jar') { $coreModels } else { $helperModels }
        $old = Get-ModelClassProof (Join-Path $tool "runner/$name") $families
        $new = Get-ModelClassProof $NewSources[$name] $families
        if ($old -cne $new) { throw "TRAINER_INCOMPATIBLE_MODEL_CLASSES $name" }
        $old
    }
    Get-TextHash (($rows -join "`n") + "`n")
}

function Get-SemanticInput($Original) {
    $file = Join-Path $corpus 'inputs.tsv'
    $rows = (Read-Small $file 1024).Split("`n")
    if ($rows.Count -ne 6 -or $rows[0] -cne 'combat-trainer/045/1' -or $rows[1] -cne $Original.pin -or
        $rows[2] -cnotmatch '^-?[0-9]{1,20}$' -or $rows[3] -cnotmatch '^[a-f0-9]{64}$' -or
        $rows[4] -cnotmatch '^[a-f0-9]{64}$' -or $rows[5] -cne '') { throw 'TRAINER_UPGRADE_SEMANTIC_PIN' }
    $result = [ordered]@{ input=(Get-Hash $file); proposals=(Get-Hash (Join-Path $corpus 'proposals.tsv')); seed=$rows[2];
        stock=$Original.stockPin; domains=[ordered]@{} }
    foreach ($domain in 'GRADED','LINKED') {
        $index = if ($domain -ceq 'GRADED') { 3 } else { 4 }
        $registry = Join-Path $corpus "$($domain.ToLowerInvariant())/registry.tsv"
        $stream = [IO.File]::OpenRead((Assert-Plain $registry -File))
        try {
            $header = [byte[]]::new(160)
            $read = $stream.Read($header)
            $end = [Array]::IndexOf($header, [byte]10, 0, $read)
            if ($end -lt 0) { throw 'TRAINER_UPGRADE_REGISTRY_HEADER' }
            $fields = $utf8.GetString($header, 0, $end).Split("`t")
        } finally { $stream.Dispose() }
        if ($fields.Count -ne 3 -or $fields[0] -cne 'combat-training-registry/040/1' -or $fields[1] -cne $rows[$index] -or
            $fields[2] -cnotmatch '^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$') { throw 'TRAINER_UPGRADE_REGISTRY_HEADER' }
        $result.domains[$domain] = [ordered]@{ model=$fields[1]; registry=$fields[2];
            store=(Get-TextHash (($fields -join "`n") + "`n")) }
    }
    $result
}

function Get-ExactVerification([string]$Json, [switch]$StoredCheckpoint) {
    $verified = $Json | ConvertFrom-Json -AsHashtable
    if ($verified.pending -isnot [bool] -or $verified.pending -or $verified.pairs -le 0 -or $verified.receipts -le 0 -or
        $verified.domains.Count -ne 2) { throw 'TRAINER_UPGRADE_REQUIRES_CLOSED_VERIFIED_CORPUS' }
    $result = [ordered]@{ pairs=$verified.pairs; receipts=$verified.receipts; pending=$false; domains=[ordered]@{} }
    foreach ($name in 'GRADED','LINKED') {
        $domain = $verified.domains[$name]
        $boundaryOK = if ($StoredCheckpoint) { $domain -and !$domain.Contains('pending') } else { $domain.pending -is [bool] -and !$domain.pending }
        if (!$boundaryOK -or $domain.receiptDigest -cnotmatch '^[a-f0-9]{64}$' -or
            $domain.pairs -le 0 -or $domain.receipts -le 0 -or $domain.campaigns -le 0) { throw 'TRAINER_UPGRADE_DOMAIN_UNVERIFIED' }
        $result.domains[$name] = [ordered]@{ pairs=$domain.pairs; receipts=$domain.receipts; campaigns=$domain.campaigns; receiptDigest=$domain.receiptDigest }
    }
    if ($result.pairs -ne ($result.domains.GRADED.pairs + $result.domains.LINKED.pairs) -or
        $result.receipts -ne ($result.domains.GRADED.receipts + $result.domains.LINKED.receipts)) { throw 'TRAINER_UPGRADE_DOMAIN_TOTAL' }
    $result
}

function Get-VerificationIdentities($Identities, $Semantic, [switch]$VerifyRegistryBytes) {
    if ($Identities.Count -ne 2) { throw 'TRAINER_UPGRADE_MISSING_IDENTITIES' }
    $result = [ordered]@{}
    foreach ($name in 'GRADED','LINKED') {
        $domain = $Identities[$name]
        $original = $Semantic.domains[$name]
        if ($domain.Count -ne 4 -or $domain.registryId -cne $original.registry -or $domain.storeFingerprint -cne $original.store -or
            $domain.storeLineage -cnotmatch '^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$' -or
            $domain.proofDigest -cnotmatch '^[a-f0-9]{64}$') { throw 'TRAINER_UPGRADE_IDENTITY_MISMATCH' }
        if ($VerifyRegistryBytes -and $domain.proofDigest -cne (Get-Hash (Join-Path $corpus "$($name.ToLowerInvariant())/registry.tsv"))) {
            throw 'TRAINER_UPGRADE_REGISTRY_PROOF_MISMATCH'
        }
        $result[$name] = [ordered]@{ registryId=$domain.registryId; storeFingerprint=$domain.storeFingerprint;
            storeLineage=$domain.storeLineage; proofDigest=$domain.proofDigest }
    }
    $result
}

function Read-Generation($Original, [string]$Pin) {
    if ($Pin -cnotmatch '^[a-f0-9]{64}$') { throw 'TRAINER_ARTIFACT_PIN' }
    $root = Assert-Plain (Join-Path $tool "generations/$Pin")
    $artifactPath = Join-Path $root 'artifacts.tsv'
    if ((Get-Hash $artifactPath) -cne $Pin) { throw 'TRAINER_GENERATION_MANIFEST_CHANGED' }
    $rows = (Read-Small $artifactPath 16384).TrimEnd("`n").Split("`n")
    if ($rows.Count -ne (1 + $Original.artifacts.Count) -or $rows[0] -cne $artifactVersion) { throw 'TRAINER_GENERATION_MANIFEST_FORMAT' }
    $hashes = [Collections.Generic.Dictionary[string,string]]::new([StringComparer]::Ordinal)
    $jars = foreach ($line in $rows[1..($rows.Count - 1)]) {
        if ($line -cnotmatch '^([A-Za-z0-9.\-]+\.jar)\t([a-f0-9]{64})$') { throw 'TRAINER_GENERATION_MANIFEST_ROW' }
        $name = $Matches[1]; $sha = $Matches[2]
        if (!$Original.artifacts.ContainsKey($name) -or !$hashes.TryAdd($name, $sha)) { throw 'TRAINER_GENERATION_ARTIFACT_SET' }
        if ($name -cin $replacementNames) {
            $file = Join-Path $root $name
            if ((Get-Hash $file) -cne $sha) { throw 'TRAINER_GENERATION_ARTIFACT_CHANGED' }
        } else {
            if ($Original.artifacts[$name] -cne $sha) { throw 'TRAINER_GENERATION_DEPENDENCY_CHANGED' }
            $file = Join-Path $tool "runner/$name"
        }
        $file
    }
    if ((Get-ArtifactManifest $hashes) -cne (Read-Small $artifactPath 16384)) { throw 'TRAINER_NONCANONICAL_GENERATION_MANIFEST' }
    $allowed = $replacementNames + @('artifacts.tsv','upgrade.json')
    foreach ($item in Get-ChildItem -Force -LiteralPath $root) {
        if ($item.Name -cnotin $allowed -or $item.PSIsContainer -or $item.Attributes -band [IO.FileAttributes]::ReparsePoint) {
            throw 'TRAINER_FOREIGN_GENERATION_FILE'
        }
    }
    if (Test-Path -LiteralPath (Join-Path $tool 'generations/libs')) { throw 'TRAINER_UNPINNED_GENERATION_DEPENDENCIES' }
    @{ pin=$Original.pin; classpath=($jars -join [IO.Path]::PathSeparator); artifactPin=$Pin; root=$root }
}

function Read-ActiveMarker {
    $marker = Read-Small $activePath 256
    $versions = @($activeVersion,$pilotActiveVersion,$legacyActiveVersion) | ForEach-Object { [regex]::Escape($_) }
    $pattern = '\A(' + ($versions -join '|') + ')\t([a-f0-9]{64})\t([a-f0-9]{64})\n\z'
    if ($marker -cnotmatch $pattern) { throw 'TRAINER_ACTIVE_GENERATION_MARKER' }
    @{ generationVersion=$Matches[1]; artifactPin=$Matches[2]; lineagePin=$Matches[3] }
}

function Confirm-GenerationProof($Original, $marker) {
    $pin = $marker.artifactPin; $proofPin = $marker.lineagePin
    $selected = Read-Generation $Original $pin
    $proofFile = Join-Path $selected.root 'upgrade.json'
    if ((Get-Hash $proofFile) -cne $proofPin) { throw 'TRAINER_UPGRADE_PROOF_CHANGED' }
    $proof = Read-Small $proofFile 16384 | ConvertFrom-Json -AsHashtable
    $semantic = Get-SemanticInput $Original
    $sources = @{}
    foreach ($name in $replacementNames) { $sources[$name] = Join-Path $selected.root $name }
    $isLegacy = $marker.generationVersion -ceq $legacyActiveVersion
    $version = if ($isLegacy) { $legacyUpgradeVersion } elseif ($marker.generationVersion -ceq $pilotActiveVersion) { $pilotUpgradeVersion } else { $upgradeVersion }
    $package = if ($isLegacy) { $legacyPackageManifestPin } else { $packageManifestPin }
    $oldPin = if ($isLegacy) { Get-TextHash (Get-ArtifactManifest $Original.artifacts) } else { $proof.parentArtifact }
    if ($proof.schema -cne $version -or $proof.packageManifest -cne $package -or
        $proof.owner -cne (Read-Small (Join-Path $tool 'owner.txt') 128).TrimEnd("`n") -or $proof.originalPin -cne $Original.pin -or
        $proof.newArtifactManifest -cne $pin -or $proof.oldArtifactManifest -cne $oldPin -or
        $proof.modelClasses -cne (Get-CompatibleModelProof $sources) -or $proof.originalFiles -cnotmatch '^[a-f0-9]{64}$' -or
        $proof.backupSha256 -cnotmatch '^[a-f0-9]{64}$' -or
        ($proof.semantic | ConvertTo-Json -Depth 8 -Compress) -cne ($semantic | ConvertTo-Json -Depth 8 -Compress)) { throw 'TRAINER_UPGRADE_PROOF_MISMATCH' }
    $null = Get-ExactVerification ($proof.checkpoint | ConvertTo-Json -Depth 8 -Compress) -StoredCheckpoint
    $null = Get-VerificationIdentities $proof.identities $semantic
    $parents = @()
    if (!$isLegacy) {
        if ($proof.parentArtifact -ceq $pin -or $proof.parentArtifact -cnotmatch '^[a-f0-9]{64}$' -or $proof.parentLineage -cnotmatch '^[a-f0-9]{64}$') {
            throw 'TRAINER_UPGRADE_PARENT_PROOF'
        }
        $parentVersion = if ($marker.generationVersion -ceq $activeVersion) { $pilotActiveVersion } else { $legacyActiveVersion }
        $parent = Confirm-GenerationProof $Original @{ generationVersion=$parentVersion; artifactPin=$proof.parentArtifact; lineagePin=$proof.parentLineage }
        $parents = $parent.generationPins
        if ($pin -cin $parents) { throw 'TRAINER_UPGRADE_CYCLIC_PROOF' }
        if ($marker.generationVersion -ceq $activeVersion -and
            ($proof.previousAdaptive.plan -cnotmatch '^[a-f0-9]{64}$' -or $proof.previousAdaptive.pairedBlocks -le 0 -or
            $proof.previousAdaptive.terminal -cne 'CURRICULUM_COMPLETE')) { throw 'TRAINER_UPGRADE_ADAPTIVE_PROOF' }
    }
    $selected.generationPins = @($pin) + $parents
    $selected.lineagePin = $proofPin
    $selected.generationVersion = $marker.generationVersion
    $selected
}

function Get-ActiveGeneration($Original) {
    Confirm-GenerationProof $Original (Read-ActiveMarker)
}

function Open-ClosedWorker {
    if ((Read-Worker).alive) { throw 'TRAINER_ALREADY_RUNNING' }
    $file = Assert-Plain (Join-Path $tool 'trainer.lock') -File
    [IO.File]::Open($file, 'Open', 'ReadWrite', 'None')
}

function Get-CheckpointFiles($Original, $Parent) {
    $files = [Collections.Generic.SortedDictionary[string,object]]::new([StringComparer]::Ordinal)
    $bytes = 0L
    $nodes = 0
    Get-ChildItem -Force -Recurse -LiteralPath $corpus | ForEach-Object {
        if ($_.Attributes -band [IO.FileAttributes]::ReparsePoint -or ++$nodes -gt 100000) { throw 'TRAINER_BACKUP_INVENTORY_BOUND' }
        if (!$_.PSIsContainer) {
            $bytes += $_.Length
            if ($bytes -gt 256MB) { throw 'TRAINER_BACKUP_CORPUS_BOUND' }
            $name = 'corpus/' + [IO.Path]::GetRelativePath($corpus, $_.FullName).Replace('\','/')
            if ($name -cnotmatch '^[A-Za-z0-9._/-]+$' -or $name -match '(^|/)\.\.?(/|$)') { throw 'TRAINER_BACKUP_FILE_NAME' }
            $files.Add($name, @{ path=$_.FullName; sha=(Get-Hash $_.FullName); bytes=$_.Length })
        }
    }
    $runnerBytes = 0L
    $names = @('input.sha256','inputs.tsv','owner.txt') + @($Original.artifacts.Keys | ForEach-Object { "runner/$_" })
    foreach ($name in $names) {
        $file = Get-Item -LiteralPath (Assert-Plain (Join-Path $tool $name) -File)
        $runnerBytes += $file.Length
        if ($runnerBytes -gt 64MB) { throw 'TRAINER_BACKUP_RUNNER_BOUND' }
        $sha = Get-Hash $file.FullName
        if (($name -ceq 'inputs.tsv' -and $sha -cne $Original.pin) -or
            ($name -clike 'runner/*' -and $sha -cne $Original.artifacts[$file.Name])) { throw 'TRAINER_BACKUP_ORIGINAL_ARTIFACT_CHANGED' }
        $files.Add("tool/$name", @{ path=$file.FullName; sha=$sha; bytes=$file.Length })
    }
    $selectedNames = @('active-generation.tsv') + @(foreach ($pin in $Parent.generationPins) {
        $replacementNames + @('artifacts.tsv','upgrade.json') | ForEach-Object { "generations/$pin/$_" }
    })
    foreach ($name in $selectedNames) {
        $file = Get-Item -LiteralPath (Assert-Plain (Join-Path $tool $name) -File)
        $runnerBytes += $file.Length
        if ($runnerBytes -gt 64MB) { throw 'TRAINER_BACKUP_RUNNER_BOUND' }
        $files.Add("tool/$name", @{ path=$file.FullName; sha=(Get-Hash $file.FullName); bytes=$file.Length })
    }
    $files
}

function Get-CheckpointManifest($Files) {
    $rows = foreach ($row in $Files.GetEnumerator()) { "$($row.Key)`t$($row.Value.bytes)`t$($row.Value.sha)" }
    ($rows -join "`n") + "`n"
}

function Get-BackupDirectory {
    if (!$BackupRoot -or ![IO.Path]::IsPathFullyQualified($BackupRoot)) { throw 'TRAINER_BACKUP_ROOT_REQUIRED' }
    $target = [IO.Path]::TrimEndingDirectorySeparator([IO.Path]::GetFullPath($BackupRoot))
    $parent = [IO.Path]::GetDirectoryName($target)
    $expected = if ($test) { $scratch } else { "D:\Backups\PhantomWorld\$upgradeTask" }
    if ($parent -ine $expected -or [IO.Path]::GetFileName($target) -cnotmatch '^[a-zA-Z0-9][a-zA-Z0-9-]{0,47}$' -or
        $target -ieq $tool -or $target -ieq $corpus) { throw 'TRAINER_BACKUP_ROOT_MISMATCH' }
    if (!$test -and !(Test-Path -LiteralPath $expected)) {
        $existing = [IO.Path]::GetPathRoot($expected)
        foreach ($part in 'Backups','PhantomWorld',$upgradeTask) {
            $next = Join-Path $existing $part
            if (!(Test-Path -LiteralPath $next)) { [void][IO.Directory]::CreateDirectory($next) }
            $existing = Assert-Plain $next
        }
    }
    $null = Assert-Plain $parent
    if (!(Test-Path -LiteralPath $target)) { [void][IO.Directory]::CreateDirectory($target) }
    Assert-Plain $target
}

function Confirm-CheckpointArchive([string]$Path, $Files, [string]$Manifest) {
    $actual = Assert-Plain $Path -File
    if ((Get-Item -LiteralPath $actual).Length -gt 325MB) { throw 'TRAINER_BACKUP_ARCHIVE_BOUND' }
    $archive = [IO.Compression.ZipFile]::OpenRead($actual)
    try {
        if ($archive.Entries.Count -ne $Files.Count + 1) { throw 'TRAINER_BACKUP_MEMBERSHIP' }
        $seen = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
        foreach ($entry in $archive.Entries) {
            if (!$seen.Add($entry.FullName)) { throw 'TRAINER_BACKUP_MEMBERSHIP' }
            $file = if ($entry.FullName -ceq 'SHA256SUMS.tsv') {
                @{ bytes=$utf8.GetByteCount($Manifest); sha=(Get-TextHash $Manifest) }
            } else { $Files[$entry.FullName] }
            if (!$file -or $entry.Length -ne $file.bytes) { throw 'TRAINER_BACKUP_MEMBERSHIP' }
            $stream = $entry.Open()
            try { $sha = Get-StreamHash $stream } finally { $stream.Dispose() }
            if ($sha -cne $file.sha) { throw 'TRAINER_BACKUP_CHECKSUM' }
        }
    } finally { $archive.Dispose() }
}

function Write-CheckpointArchive($Files, [string]$Manifest) {
    $root = Get-BackupDirectory
    $path = Join-Path $root 'checkpoint.zip'
    $pending = "$path.pending"
    $hashPath = "$path.sha256"
    $ownerPath = Join-Path $root 'owner.tsv'
    $owner = (Read-Small (Join-Path $tool 'owner.txt') 128).TrimEnd("`n")
    $ownerText = "$upgradeVersion`t$owner`t$(Get-TextHash $Manifest)`n"
    foreach ($item in Get-ChildItem -Force -LiteralPath $root) {
        if ($item.Name -cnotin @('owner.tsv','owner.tsv.pending','checkpoint.zip','checkpoint.zip.pending','checkpoint.zip.sha256','checkpoint.zip.sha256.pending') -or
            $item.PSIsContainer -or $item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'TRAINER_BACKUP_FOREIGN_CONTENT' }
    }
    if (Test-Path -LiteralPath $ownerPath) {
        if (!$Recover -or (Read-Small $ownerPath 256) -cne $ownerText) { throw 'TRAINER_BACKUP_CHECKPOINT_MISMATCH' }
    } else {
        if (@(Get-ChildItem -Force -LiteralPath $root | Where-Object Name -cne 'owner.tsv.pending').Count) { throw 'TRAINER_BACKUP_FOREIGN_CONTENT' }
        Write-UpgradeText $ownerPath $ownerText
    }
    if (!(Test-Path -LiteralPath $path)) {
        if (Test-Path -LiteralPath $pending) { [IO.File]::Delete((Assert-Plain $pending -File)) }
        $handle = [IO.File]::Open($pending, 'CreateNew', 'ReadWrite', 'None')
        try {
            $archive = [IO.Compression.ZipArchive]::new($handle, [IO.Compression.ZipArchiveMode]::Create, $true)
            try {
                foreach ($file in $Files.GetEnumerator()) {
                    [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, $file.Value.path, $file.Key, 'Optimal')
                }
                $stream = $archive.CreateEntry('SHA256SUMS.tsv').Open()
                try { $stream.Write($utf8.GetBytes($Manifest)) } finally { $stream.Dispose() }
            } finally { $archive.Dispose() }
            $handle.Flush($true)
        } finally { $handle.Dispose() }
        Confirm-CheckpointArchive $pending $Files $Manifest
        [IO.File]::Move($pending, $path)
    } else { Confirm-CheckpointArchive $path $Files $Manifest }
    $pin = Get-Hash $path
    if (Test-Path -LiteralPath $hashPath) {
        if ((Read-Small $hashPath 128) -cne "$pin`n") { throw 'TRAINER_BACKUP_CHECKSUM' }
    } else { Write-UpgradeText $hashPath "$pin`n" }
    @{ sha=$pin; bytes=(Get-Item -LiteralPath $path).Length; path=$path }
}

function Copy-UpgradeArtifact([string]$Source, [string]$Destination, [string]$Pin) {
    if (Test-Path -LiteralPath $Destination) {
        if (!$Recover -or (Get-Hash $Destination) -cne $Pin) { throw 'TRAINER_UPGRADE_STAGED_ARTIFACT_MISMATCH' }
        return
    }
    $pending = "$Destination.pending"
    if (Test-Path -LiteralPath $pending) {
        if (!$Recover) { throw 'TRAINER_UPGRADE_STAGING_REQUIRES_RECOVER' }
        [IO.File]::Delete((Assert-Plain $pending -File))
    }
    [IO.File]::Copy((Assert-Plain $Source -File), $pending)
    if ((Get-Hash $pending) -cne $Pin) { throw 'TRAINER_UPGRADE_ARTIFACT_COPY_MISMATCH' }
    $stream = [IO.File]::Open($pending, 'Open', 'ReadWrite', 'None')
    try { $stream.Flush($true) } finally { $stream.Dispose() }
    [IO.File]::Move($pending, $Destination)
}

function Install-TrainerUpgrade($Original) {
    if (!$BuildRoot -or !$BackupRoot) { throw 'TRAINER_UPGRADE_BUILD_AND_BACKUP_REQUIRED' }
    $build = Assert-Plain $BuildRoot
    $null = Assert-Scratch (Split-Path -Parent $build) -ForUpgrade
    if ((Split-Path -Leaf $build) -cne 'build') { throw 'TRAINER_BUILD_ROOT_MISMATCH' }
    $sources = @{ 'PhantomCombatTrainer.jar' = (Join-Path $build 'combat-trainer/PhantomCombatTrainer.jar');
        'TrainerCore.jar' = (Join-Path $build 'dist/libs/GameServer.jar') }
    $hashes = [Collections.Generic.Dictionary[string,string]]::new($Original.artifacts, [StringComparer]::Ordinal)
    foreach ($name in $replacementNames) { $hashes[$name] = Get-Hash $sources[$name] }
    $artifactText = Get-ArtifactManifest $hashes
    $pin = Get-TextHash $artifactText
    if (!$test -and $Original.pin -cne $expected045Pin) { throw 'TRAINER_UPGRADE_UNEXPECTED_045_PIN' }
    if ((!$test -and !$ExpectedArtifactPin) -or ($ExpectedArtifactPin -and $ExpectedArtifactPin -cne $pin))
    { throw 'TRAINER_UPGRADE_REQUIRES_TESTED_ARTIFACT_PIN' }
    if (!(Test-Path -LiteralPath $activePath)) { throw 'TRAINER_049_FULL_REQUIRES_PILOT_GENERATION' }
    $parent = Get-ActiveGeneration $Original
    if ($parent.generationVersion -ceq $activeVersion) {
        if ($parent.artifactPin -cne $pin) { throw 'TRAINER_UPGRADE_UNKNOWN_GENERATION' }
        $selected = $parent
        @{ state='ALREADY_UPGRADED'; artifactPin=$pin; lineagePin=$selected.lineagePin } | ConvertTo-Json -Compress
        return
    }
    if ($parent.generationVersion -cne $pilotActiveVersion) { throw 'TRAINER_049_FULL_REQUIRES_PILOT_GENERATION' }
    $priorActive = Read-Small $activePath 256
    if (!$test) { $null = Get-BartzHealth }
    $model = Get-CompatibleModelProof $sources
    $semantic = Get-SemanticInput $Original
    $oldJson = Invoke-Trainer $parent 'verify' $offlineHealth
    $old = Get-ExactVerification $oldJson
    $previous = ($oldJson | ConvertFrom-Json -AsHashtable).adaptive
    if ($previous.plan -cnotmatch '^[a-f0-9]{64}$' -or $previous.pairedBlocks -le 0 -or $previous.terminal -cne 'CURRICULUM_COMPLETE') {
        throw 'TRAINER_UPGRADE_REQUIRES_TERMINAL_ADAPTIVE_PILOT'
    }
    $workerLock = Open-ClosedWorker
    try {
        $files = Get-CheckpointFiles $Original $parent
        $checkpoint = Get-CheckpointManifest $files
        $backup = Write-CheckpointArchive $files $checkpoint
        $generations = Join-Path $tool 'generations'
        if (!(Test-Path -LiteralPath $generations)) { [void][IO.Directory]::CreateDirectory($generations) }
        $null = Assert-Plain $generations
        $stage = Join-Path $generations $pin
        foreach ($item in Get-ChildItem -Force -LiteralPath $generations) {
            if (($item.FullName -ine $stage -and $item.Name -cnotin $parent.generationPins) -or !$item.PSIsContainer -or $item.Attributes -band [IO.FileAttributes]::ReparsePoint) {
                throw 'TRAINER_UPGRADE_FOREIGN_GENERATION'
            }
        }
        if (Test-Path -LiteralPath $stage) {
            if (!$Recover) { throw 'TRAINER_UPGRADE_STAGING_REQUIRES_RECOVER' }
        } else { [void][IO.Directory]::CreateDirectory($stage) }
        foreach ($name in $replacementNames) { Copy-UpgradeArtifact $sources[$name] (Join-Path $stage $name) $hashes[$name] }
        $manifest = Join-Path $stage 'artifacts.tsv'
        if (Test-Path -LiteralPath $manifest) {
            if ((Read-Small $manifest 16384) -cne $artifactText) { throw 'TRAINER_UPGRADE_STAGED_MANIFEST_MISMATCH' }
        } else { Write-UpgradeText $manifest $artifactText }
        $pending = Join-Path $stage 'upgrade.json.pending'
        if (Test-Path -LiteralPath $pending) {
            if (!$Recover -or (Test-Path -LiteralPath (Join-Path $stage 'upgrade.json'))) { throw 'TRAINER_UPGRADE_STAGING_REQUIRES_RECOVER' }
            [IO.File]::Delete((Assert-Plain $pending -File))
        }
        $selected = Read-Generation $Original $pin
    } finally { $workerLock.Dispose() }

    $freshJson = Invoke-Trainer $selected 'verify' $offlineHealth
    $fresh = Get-ExactVerification $freshJson
    if (($old | ConvertTo-Json -Depth 8 -Compress) -cne ($fresh | ConvertTo-Json -Depth 8 -Compress)) {
        throw 'TRAINER_UPGRADE_CHANGED_EXACT_CORPUS'
    }
    $freshAdaptive = ($freshJson | ConvertFrom-Json -AsHashtable).adaptive
    foreach ($key in 'plan','cutoff','pairedBlocks','pairLimit','terminal','startedUtc','deadlineUtc','outcomes') {
        if (($previous[$key] | ConvertTo-Json -Depth 8 -Compress) -cne ($freshAdaptive[$key] | ConvertTo-Json -Depth 8 -Compress)) {
            throw "TRAINER_UPGRADE_CHANGED_ADAPTIVE_CHECKPOINT $key"
        }
    }
    if ($previous.cells.Count -ne $freshAdaptive.cells.Count) { throw 'TRAINER_UPGRADE_CHANGED_ADAPTIVE_CELL_COUNT' }
    for ($cell = 0; $cell -lt $previous.cells.Count; $cell++) {
        foreach ($key in 'fixture','class','level','target','hpBand','mpBand','pairedBlocks','state','preferred') {
            if ($previous.cells[$cell][$key] -cne $freshAdaptive.cells[$cell][$key]) {
                throw "TRAINER_UPGRADE_CHANGED_ADAPTIVE_CELL $cell $key"
            }
        }
    }
    $workerLock = Open-ClosedWorker
    try {
        $checkedInputs = Confirm-Inputs -CurrentStock
        if ($checkedInputs.pin -cne $Original.pin -or $checkedInputs.stockPin -cne $Original.stockPin) { throw 'TRAINER_UPGRADE_INPUTS_CHANGED' }
        if ((Get-CheckpointManifest (Get-CheckpointFiles $Original $parent)) -cne $checkpoint) { throw 'TRAINER_UPGRADE_CHANGED_CHECKPOINT_BYTES' }
        $identities = Get-VerificationIdentities ($freshJson | ConvertFrom-Json -AsHashtable).identities $semantic -VerifyRegistryBytes
        $proof = [ordered]@{ schema=$upgradeVersion; packageManifest=$packageManifestPin;
            owner=(Read-Small (Join-Path $tool 'owner.txt') 128).TrimEnd("`n"); originalPin=$Original.pin;
            oldArtifactManifest=$parent.artifactPin; newArtifactManifest=$pin; parentArtifact=$parent.artifactPin; parentLineage=$parent.lineagePin;
            semantic=$semantic; modelClasses=$model; checkpoint=$old; identities=$identities;
            previousAdaptive=@{plan=$previous.plan;pairedBlocks=$previous.pairedBlocks;terminal=$previous.terminal};
            originalFiles=(Get-TextHash $checkpoint); backupSha256=$backup.sha }
        $proofText = ($proof | ConvertTo-Json -Depth 8 -Compress) + "`n"
        $proofFile = Join-Path $selected.root 'upgrade.json'
        if (Test-Path -LiteralPath $proofFile) {
            if ((Read-Small $proofFile 16384) -cne $proofText) { throw 'TRAINER_UPGRADE_STAGED_PROOF_MISMATCH' }
        } else { Write-UpgradeText $proofFile $proofText }
        if ($InterruptBeforeActivation) { throw 'TRAINER_TEST_INTERRUPTED_UPGRADE_PUBLISH' }
        if ((Read-Small $activePath 256) -cne $priorActive) { throw 'TRAINER_UPGRADE_UNEXPECTED_ACTIVATION' }
        $proofPin = Get-Hash $proofFile
        Write-Control $activePath "$activeVersion`t$pin`t$proofPin`n"
        @{ state='UPGRADED'; artifactPin=$pin; lineagePin=$proofPin; originalPin=$Original.pin; checkpoint=$fresh;
            backup=$backup; semantic=$semantic; identities=$identities } | ConvertTo-Json -Depth 8 -Compress
    } finally { $workerLock.Dispose() }
}
