namespace Spotless.Core;

public enum RepeatMode { Off, All, One }

/// <summary>Id identifies an occurrence, not a file. Two copies of one song have distinct IDs.</summary>
public sealed record QueueItem(Guid Id, string TrackId);

public sealed class QueueSnapshot
{
    public List<QueueItem> Items { get; set; } = [];
    public Guid? CurrentId { get; set; }
    public RepeatMode Repeat { get; set; }
    public bool Shuffle { get; set; }
    public List<Guid> OriginalOrder { get; set; } = [];
}

/// <summary>
/// A single-owner UI queue. The engine decides when an item should actually play;
/// a failed step at either end returns null and leaves the current item selected.
/// </summary>
public sealed class PlaybackQueue
{
    private readonly List<QueueItem> _items = [];
    private readonly List<Guid> _original = [];
    private Removed? _removed;
    private bool _shuffle;

    public PlaybackQueue() => Items = _items.AsReadOnly();
    public IReadOnlyList<QueueItem> Items { get; }
    public int CurrentIndex { get; private set; } = -1;
    public QueueItem? Current => CurrentIndex < 0 ? null : _items[CurrentIndex];
    public RepeatMode Repeat { get; set; }
    public bool CanUndo => _removed != null;

    public bool Shuffle
    {
        get => _shuffle;
        set
        {
            if (value == _shuffle) return;
            if (value)
            {
                _original.AddRange(_items.Select(i => i.Id));
                ShuffleUpcoming();
            }
            else
            {
                var playing = Current?.Id;
                var byId = _items.ToDictionary(item => item.Id);
                _items.Clear();
                foreach (var id in _original) _items.Add(byId[id]);
                _original.Clear();
                CurrentIndex = _items.FindIndex(i => i.Id == playing);
            }
            _shuffle = value;
        }
    }

    private void ShuffleUpcoming()
    {
        // Already played items and their order remain stable.
        for (int i = _items.Count - 1; i > CurrentIndex + 1; --i)
        {
            int j = Random.Shared.Next(CurrentIndex + 1, i + 1);
            (_items[i], _items[j]) = (_items[j], _items[i]);
        }
    }

    public void Clear()
    {
        _items.Clear();
        _original.Clear();
        _removed = null;
        CurrentIndex = -1;
    }

    public void Replace(IEnumerable<string> trackIds, int startIndex = 0)
    {
        // First materialize: callers may be projecting this queue's current Items.
        var rows = trackIds.Where(id => !string.IsNullOrWhiteSpace(id))
            .Select(id => new QueueItem(Guid.NewGuid(), id)).ToList();
        Clear();
        if (rows.Count == 0) return;
        _items.AddRange(rows);
        CurrentIndex = Math.Clamp(startIndex, 0, rows.Count - 1);
        if (!_shuffle) return;
        _original.AddRange(rows.Select(i => i.Id));
        // A new shuffled playlist has no history. Starting on its last
        // song must still allow every other item to play before stopping.
        if (CurrentIndex > 0)
        {
            (_items[0], _items[CurrentIndex]) = (_items[CurrentIndex], _items[0]);
            CurrentIndex = 0;
        }
        ShuffleUpcoming();
    }

    public QueueItem Enqueue(string trackId, bool playNext = false)
    {
        ArgumentException.ThrowIfNullOrWhiteSpace(trackId);
        var item = new QueueItem(Guid.NewGuid(), trackId);
        if (_shuffle)
        {
            if (playNext && Current != null) _original.Insert(_original.IndexOf(Current.Id) + 1, item.Id);
            else _original.Add(item.Id);
        }
        _items.Insert(playNext ? CurrentIndex + 1 : _items.Count, item);
        if (CurrentIndex < 0) CurrentIndex = 0;
        return item;
    }

    public QueueItem? Select(Guid id)
    {
        int at = _items.FindIndex(i => i.Id == id);
        if (at < 0) return null;
        CurrentIndex = at;
        return Current;
    }

    public QueueItem? Next(bool automatic = false)
    {
        if (Current == null) return null;
        if (automatic && Repeat == RepeatMode.One) return Current;
        if (CurrentIndex + 1 < _items.Count) CurrentIndex++;
        else if (Repeat == RepeatMode.All) CurrentIndex = 0;
        else return null;
        return Current;
    }

    public QueueItem? Previous()
    {
        if (Current == null) return null;
        if (CurrentIndex > 0) CurrentIndex--;
        else if (Repeat == RepeatMode.All) CurrentIndex = _items.Count - 1;
        else return null;
        return Current;
    }

    public bool Move(Guid id, int toIndex)
    {
        var from = _items.FindIndex(i => i.Id == id);
        if (from < 0 || toIndex < 0 || toIndex >= _items.Count) return false;
        if (from == toIndex) return true;
        var playing = Current!.Id;
        var item = _items[from];
        _items.RemoveAt(from);
        _items.Insert(toIndex, item);
        if (_shuffle)
        {
            _original.Remove(id);
            int slot = toIndex == 0 ? 0 : _original.IndexOf(_items[toIndex - 1].Id) + 1;
            _original.Insert(slot, id);
        }
        CurrentIndex = _items.FindIndex(i => i.Id == playing);
        return true;
    }

    private sealed record Removed(QueueItem Item, int OrderIndex, int NormalIndex, bool Shuffled,
        Guid? Following, Guid? Previous);

    public bool Remove(Guid id)
    {
        int index = _items.FindIndex(i => i.Id == id);
        if (index < 0) return false;
        _removed = new Removed(_items[index], index, _shuffle ? _original.IndexOf(id) : index, _shuffle,
            index + 1 < _items.Count ? _items[index + 1].Id : null, index > 0 ? _items[index - 1].Id : null);
        _items.RemoveAt(index);
        if (_shuffle) _original.Remove(id);
        if (index < CurrentIndex || CurrentIndex == _items.Count) CurrentIndex--;
        return true;
    }

    public bool UndoRemove()
    {
        if (_removed is not { } removed) return false;
        _removed = null;
        int index = removed.NormalIndex;
        if (_shuffle == removed.Shuffled)
        {
            int next = _items.FindIndex(i => i.Id == removed.Following);
            int prior = _items.FindIndex(i => i.Id == removed.Previous);
            index = next >= 0 ? next : prior >= 0 ? prior + 1 : removed.OrderIndex;
        }
        if (_shuffle) _original.Insert(Math.Clamp(removed.NormalIndex, 0, _original.Count), removed.Item.Id);
        index = Math.Clamp(index, 0, _items.Count);
        _items.Insert(index, removed.Item);
        if (CurrentIndex < 0) CurrentIndex = 0;
        else if (index <= CurrentIndex) CurrentIndex++;
        return true;
    }

    public QueueSnapshot Snapshot() => new()
    {
        Items = [.. _items], CurrentId = Current?.Id, Repeat = Repeat, Shuffle = _shuffle,
        OriginalOrder = [.. _original]
    };

    /// <summary>Restore exact shuffled order; repair malformed snapshots without deduplicating songs.</summary>
    public void Restore(QueueSnapshot? snapshot)
    {
        Clear();
        Repeat = snapshot != null && Enum.IsDefined(snapshot.Repeat) ? snapshot.Repeat : RepeatMode.Off;
        _shuffle = snapshot?.Shuffle == true;
        if (snapshot?.Items == null) return;
        var ids = new HashSet<Guid>();
        foreach (var item in snapshot.Items)
        {
            if (item == null || string.IsNullOrWhiteSpace(item.TrackId)) continue;
            var id = item.Id;
            if (id == Guid.Empty || !ids.Add(id))
            {
                do { id = Guid.NewGuid(); } while (!ids.Add(id));
            }
            _items.Add(id == item.Id ? item : item with { Id = id });
        }
        if (_shuffle)
        {
            if (snapshot.OriginalOrder != null)
                foreach (var id in snapshot.OriginalOrder)
                    if (ids.Remove(id)) _original.Add(id);
            foreach (var row in _items)
                if (ids.Remove(row.Id)) _original.Add(row.Id);
        }
        CurrentIndex = _items.FindIndex(i => i.Id == snapshot.CurrentId);
        if (CurrentIndex < 0 && _items.Count > 0) CurrentIndex = 0;
    }
}
