using System.Diagnostics;
using System.Security.Cryptography;
using Spotless.Core;
using Spotless.Windows.Playback;

if (args.Length != 2) throw new ArgumentException("Expected fixture and generated demo directories.");
string fixtures = Path.GetFullPath(args[0]), demo = Path.GetFullPath(args[1]);
var temp = Directory.CreateTempSubdirectory("SpotlessChecks-");
int checks = 0;
void Check(bool ok, string label)
{
    checks++;
    if (!ok) throw new InvalidOperationException($"Failed #{checks}: {label}");
}
async Task Expect<T>(Func<Task> body, string label) where T : Exception
{
    try { await body(); } catch (T) { checks++; return; }
    throw new InvalidOperationException($"Expected {typeof(T).Name}: {label}");
}
try
{
    int repetitions = PlaybackChecks.CheckIntents();
    var tone = PlaybackChecks.AnalyzeTone(File.ReadAllBytes(Path.Combine(fixtures, "tone.wav")));
    Check(repetitions == 4096 && tone.Frames == 176400 && Math.Abs(tone.FrequencyHz - 440) < 1,
        "generated reference and transport intent");
    Console.WriteLine($"Playback: {repetitions:N0} intent sequences; {tone.Frames} frames at {tone.FrequencyHz} Hz.");
    TestQueue();
    TestLibrary();
    await TestScannerAndLyrics();
    await TestPersistence();
    Console.WriteLine($"PASS: {checks:N0} assertions; queue, catalogue, import, lyrics, data recovery.");
}
finally
{
    temp.Delete(recursive: true);
}

void TestQueue()
{
    var q = new PlaybackQueue();
    Check(q.Next() == null && q.Previous() == null && q.Current == null && !q.CanUndo, "empty");
    q.Replace(["a", "b", "a", "c"], 2);
    var ids = q.Items.Select(i => i.Id).ToArray();
    Check(q.Current?.Id == ids[2] && ids[0] != ids[2], "repeat occurrence");
    Check(q.Remove(ids[0]) && q.Current?.Id == ids[2] && q.CurrentIndex == 1, "earlier duplicate removed");
    Check(q.UndoRemove() && !q.UndoRemove() && q.Items.Select(i => i.Id).SequenceEqual(ids), "precise undo");
    Check(q.Move(ids[2], 0) && q.CurrentIndex == 0 && q.Current?.Id == ids[2], "moving current");
    var inserted = q.Enqueue("manual", playNext: true);
    Check(q.Next()?.Id == inserted.Id && q.Previous()?.Id == ids[2], "manual precedes generated");
    q.Repeat = RepeatMode.One;
    Check(q.Next(true)?.Id == ids[2] && q.Next()?.Id == inserted.Id, "repeat one does not trap skip");
    q.Repeat = RepeatMode.All;
    q.Select(q.Items[^1].Id);
    Check(q.Next(true)?.Id == ids[2] && q.Previous() == q.Items[^1], "repeat all wraps both edges");
    q.Repeat = RepeatMode.Off;
    var before = q.Current;
    Check(q.Next(true) == null && q.Current == before, "end does not erase current");
    q.Replace(Enumerable.Range(0, 10000).Select(i => $"t{i % 37}"), 123);
    var original = q.Items.ToArray();
    q.Shuffle = true;
    Check(q.Items.Take(124).SequenceEqual(original.Take(124)), "shuffle preserves history");
    var snapshot = q.Snapshot();
    var restored = new PlaybackQueue();
    restored.Restore(snapshot);
    Check(restored.Current == q.Current && restored.Items.SequenceEqual(q.Items), "10k exact shuffle restore");
    restored.Shuffle = false;
    Check(restored.Items.SequenceEqual(original), "unshuffle");
    q.Replace(["a", "b", "c", "d"], 3);
    Check(q.Current?.TrackId == "d" && q.CurrentIndex == 0, "fresh shuffle starts at selected last track");
    var heard = new HashSet<string> { q.Current!.TrackId };
    while (q.Next(true) is { } played) Check(heard.Add(played.TrackId), "fresh shuffle visits once");
    Check(heard.SetEquals(["a", "b", "c", "d"]), "fresh shuffle covers the whole list");
    q.Shuffle = false;
    Check(q.Items.Select(i => i.TrackId).SequenceEqual(["a", "b", "c", "d"]), "fresh shuffle restores natural order");
    var dup = new QueueItem(Guid.NewGuid(), "same");
    q.Restore(new QueueSnapshot
    {
        Shuffle = true, Items = [dup, dup, new(Guid.Empty, "b"), new(Guid.NewGuid(), "")],
        OriginalOrder = [Guid.NewGuid(), dup.Id, dup.Id], Repeat = (RepeatMode)999
    });
    q.Shuffle = false;
    Check(q.Items.Count == 3 && q.Items.Select(i => i.Id).Distinct().Count() == 3
        && q.Repeat == RepeatMode.Off, "invalid persisted values resilient");
    var rng = new Random(8253);
    q.Replace(Enumerable.Range(0, 40).Select(i => $"track{i % 7}"));
    var started = Stopwatch.StartNew();
    for (var i = 0; i < 25000; i++)
    {
        if (q.Items.Count > 120) q.Replace(q.Items.Take(30).Select(row => row.TrackId));
        if (q.Items.Count == 0) q.Enqueue("fresh");
        int count = q.Items.Count;
        var current = q.Current;
        var chosen = q.Items[rng.Next(count)];
        switch (rng.Next(11))
        {
            case 0:
                var next = q.Enqueue($"new{rng.Next(8)}", true);
                Check(q.Items[q.CurrentIndex + 1] == next, "play next placement");
                break;
            case 1: Check(q.Remove(chosen.Id) && !q.Remove(chosen.Id), "single occurrence removal"); break;
            case 2: Check(q.Move(chosen.Id, rng.Next(count)) && q.Current == current, "move identity"); break;
            case 3: q.Next(rng.Next(2) == 0); break;
            case 4: q.Previous(); break;
            case 5: q.Shuffle = !q.Shuffle; Check(q.Current == current, "active item survives shuffle"); break;
            case 6: q.UndoRemove(); break;
            case 7: q.Repeat = (RepeatMode)rng.Next(3); break;
            case 8: Check(q.Select(chosen.Id) == chosen && q.Select(Guid.Empty) == null, "selection"); break;
            case 9:
                var old = q.Snapshot();
                q.Restore(old);
                Check(q.Items.SequenceEqual(old.Items) && q.Current == current
                    && q.Shuffle == old.Shuffle && q.Repeat == old.Repeat, "snapshot fidelity");
                break;
            default: q.Enqueue("duplicate"); break;
        }
        Check(q.Items.Count == 0 ? q.CurrentIndex == -1 && q.Current == null
            : q.CurrentIndex >= 0 && q.CurrentIndex < q.Items.Count && q.Current == q.Items[q.CurrentIndex],
            "queue cursor " + i);
        Check(q.Items.Select(row => row.Id).Distinct().Count() == q.Items.Count, "stable IDs " + i);
        if (q.Shuffle)
            Check(q.Snapshot().OriginalOrder.ToHashSet().SetEquals(q.Items.Select(row => row.Id)), "shuffle membership " + i);
    }
    q.Clear();
    Check(q.Current == null && !q.UndoRemove(), "no undo across queue replacement");
    Console.WriteLine($"Queue: 10,000 entries; 25,000 mixed operations in {started.ElapsedMilliseconds} ms.");
}

void TestLibrary()
{
    Track[] rows =
    [
        new("a", "காதல்", "Tamil", "One", TimeSpan.Zero, 2025, TrackNumber:2),
        new("b", "இசை", "Tamil", "One", TimeSpan.Zero, 2025, TrackNumber:1),
        new("c", "संगीत", "Hindi", "One", TimeSpan.Zero, 2026),
        new("d", "Café", "Diacritic", "Three", TimeSpan.Zero, 2021)
    ];
    var albums = LibraryIndex.Albums(rows);
    Check(albums.Count == 3 && albums.Single(a => a.Artist == "Tamil").Tracks[0].Id == "b",
        "same-named albums owned by different artists / track sort");
    Check(LibraryIndex.Artists(rows).Count == 3, "artist group");
    foreach (var (query, id) in new[] { ("காதல்", "a"), ("இசை", "b"), ("संगीत", "c"), ("CAFE 2021", "d") })
        Check(LibraryIndex.Search(rows, query).Single().Id == id, "search " + query);
    Check(LibraryIndex.Search(rows, "no matching album").Count == 0, "empty search");
    var large = Enumerable.Range(0, 20000)
        .Select(i => new Track($"path{i}", $"title{i}", $"artist{i % 20}", $"album{i % 500}", TimeSpan.Zero))
        .ToArray();
    Check(LibraryIndex.Search(large, "title19999").Single().Id == "path19999", "last of 20,000");
    Check(LibraryIndex.Albums(large).Count == 500 && LibraryIndex.Artists(large).Count == 20, "large library groups");
    Console.WriteLine("Library: multilingual search, album ownership and 20,000-row catalogue.");
}

async Task TestScannerAndLyrics()
{
    string tone = Path.Combine(fixtures, "tone.flac"), wave = Path.Combine(fixtures, "tone.wav");
    var digest = SHA256.HashData(File.ReadAllBytes(tone));
    var result = await LibraryScanner.ScanFilesAsync([tone, wave, tone, "https://example.invalid/media.flac"]);
    Check(result.Tracks.Count == 2 && result.Tracks[0].Path == tone, "selected order, local only, unique");
    var flac = result.Tracks[0];
    Check(flac.Title == "Reference tone" && flac.Artist == "Spotless test" && flac.Album == "QA" &&
        flac.Year == 2026 && flac.TrackNumber == 1, "FLAC comments");
    Check(result.Tracks.All(t => Math.Abs(t.Duration.TotalSeconds - 4) < .001), "WAV and FLAC durations");
    var samples = await LibraryScanner.ScanAsync(demo);
    Check(samples.Tracks.Count >= 5 && samples.Tracks.All(t => File.Exists(t.ArtPath) && t.Duration > TimeSpan.Zero),
        "demo import, covers, durations");
    var cues = await LrcParser.LoadAsync(tone);
    Check(cues.Count == 3 && cues[1].Text == "இசை" && cues[^1].Text == "संगीत", "unicode cues");
    Check(LrcParser.FindIndex(cues, TimeSpan.FromMilliseconds(1499)) == 0 &&
        LrcParser.FindIndex(cues, TimeSpan.FromMilliseconds(1500)) == 1 &&
        LrcParser.FindIndex(cues, TimeSpan.FromMilliseconds(10)) == 0, "cue transition/backward seek");
    var lrc = LrcParser.Parse("[00:02.0][00:04.25]multi\n[bad]ignored\n[00:01.50]early\n[offset:-250]");
    Check(lrc.Count == 3 && lrc[0].Time == TimeSpan.FromMilliseconds(1250) && lrc[2].Time == TimeSpan.FromSeconds(4)
        && LrcParser.FindIndex(lrc, TimeSpan.Zero) == -1, "multi-stamp, sorted, offset, before first");
    Check(LrcParser.Parse(new string('[', 3000000)).Count == 0, "bounded malformed lyrics");
    var source = Directory.CreateDirectory(Path.Combine(temp.FullName, "Music space தமிழ்"));
    File.Copy(tone, Path.Combine(source.FullName, "upper.FLAC"));
    File.WriteAllBytes(Path.Combine(source.FullName, "04 - Artist - Title.mp3"), [1, 2, 3]);
    File.WriteAllBytes(Path.Combine(source.FullName, "empty.wav"), []);
    File.WriteAllBytes(Path.Combine(source.FullName, "file.exe"), [42]);
    var nested = Directory.CreateDirectory(Path.Combine(source.FullName, "sub"));
    File.Copy(wave, Path.Combine(nested.FullName, "track.wav"));
    var mixed = await LibraryScanner.ScanAsync(source.FullName);
    Check(mixed.Tracks.Count == 3 && mixed.Skipped > 0 &&
        mixed.Tracks.Single(t => t.Path.EndsWith(".mp3")).Title == "Title", "recursive import / malformed metadata fallback");
    var missing = await LibraryScanner.ScanAsync(Path.Combine(source.FullName, "unknown"));
    Check(missing.Tracks.Count == 0 && missing.Skipped > 0, "missing folder");
    var cancelled = new CancellationToken(true);
    await Expect<OperationCanceledException>(() => LibraryScanner.ScanAsync(source.FullName, cancelled), "cancelled scan");
    await Expect<OperationCanceledException>(() => LrcParser.LoadAsync(tone, cancelled), "cancelled lyrics");
    Check(SHA256.HashData(File.ReadAllBytes(tone)).SequenceEqual(digest), "source bytes unchanged");
    Console.WriteLine("Media: read-only scanner, demo, UTF-8 LRC, malformed metadata and cancellation.");
}

async Task TestPersistence()
{
    string root = Path.Combine(temp.FullName, "state");
    var store = new LibraryStore(root);
    var state = await store.LoadAsync();
    string audio = Path.Combine(fixtures, "tone.flac");
    state.Favorites.Add(audio);
    state.Folders.Add(fixtures);
    state.Files.Add(audio);
    state.Playlists.Add(new Playlist { Name = "அன்பு", TrackIds = [audio, audio] });
    var queue = new PlaybackQueue();
    queue.Replace([audio, audio], 1);
    state.Queue = queue.Snapshot();
    state.Settings["theme"] = "glass";
    var saving = store.SaveAsync(state);
    state.Playlists[0].TrackIds.Clear();
    await saving;
    var restored = await new LibraryStore(root).LoadAsync();
    Check(restored.Playlists.Single().TrackIds.Count == 2 && restored.Playlists[0].Id == state.Playlists[0].Id
        && restored.Queue.CurrentId == queue.Current?.Id && restored.Favorites.Contains(audio)
        && restored.Files.Contains(audio) && restored.Settings["theme"] == "glass", "atomic snapshot and restart");
    await Task.WhenAll(Enumerable.Range(0, 32).Select(i =>
    {
        restored.Settings["revision"] = i.ToString();
        return store.SaveAsync(restored);
    }));
    Check((await store.LoadAsync()).Settings.ContainsKey("revision"), "serialized writes");
    Check(!Directory.EnumerateFiles(root, "*.tmp").Any(), "no temporary residue");
    await Expect<OperationCanceledException>(() => store.SaveAsync(restored, new CancellationToken(true)), "cancelled write");
    var main = Path.Combine(root, "library.json");
    File.WriteAllText(main, "{bad");
    var recovered = await store.LoadAsync();
    Check(recovered.Favorites.Contains(audio), "primary corrupt, fallback readable");
    await store.SaveAsync(recovered);
    File.WriteAllText(main, "{bad");
    Check((await new LibraryStore(root).LoadAsync()).Favorites.Contains(audio), "recovery save kept the good backup intact");
    File.WriteAllText(main + ".bak", "broken");
    await Expect<InvalidDataException>(() => store.LoadAsync(), "both corrupt, refuse destructive reset");
    Check(File.ReadAllText(main) == "{bad", "unreadable data preserved");
    Console.WriteLine("Persistence: restart, 32 concurrent saves, cancellation, damaged primary/backup.");
}
