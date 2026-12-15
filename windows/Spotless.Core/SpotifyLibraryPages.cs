namespace Spotless.Core;

/// <summary>
/// Bounded accumulator for ordered pages. Feed raw slots, including explicit null
/// items represented by an unavailable slot. Never derive an offset from filtered
/// rows or follow an unvalidated next-page URL here.
/// </summary>
public sealed class SpotifyPagedRead<T>
{
    private const int LargestLimit = 100_000;
    private readonly int _maxItems;
    private readonly List<T> _items = [];
    private int? _declaredTotal;
    private SpotifyReadStatus _status = SpotifyReadStatus.NotRequested;
    private SpotifyReadProblem _problem;
    private DateTimeOffset? _retryAfter;

    public SpotifyPagedRead(int maxItems = 10_000)
    {
        if (maxItems is < 1 or > LargestLimit)
            throw new ArgumentOutOfRangeException(nameof(maxItems));
        _maxItems = maxItems;
    }

    public int ExpectedOffset { get; private set; }
    public bool IsFinished => _status != SpotifyReadStatus.NotRequested;

    public bool TryAppend(int offset, int? reportedTotal, IReadOnlyList<T> rawSlots, int? nextOffset)
    {
        ArgumentNullException.ThrowIfNull(rawSlots);
        if (IsFinished) return false;
        long end = (long)offset + rawSlots.Count;
        if (offset != ExpectedOffset || reportedTotal < 0 || end > int.MaxValue
            || (_declaredTotal != null && reportedTotal != _declaredTotal)
            || (reportedTotal != null && end > reportedTotal)
            || (nextOffset != null && (rawSlots.Count == 0 || nextOffset != end
                || (reportedTotal != null && end >= reportedTotal))))
        {
            Fail(SpotifyReadProblem.InvalidResponse);
            return false;
        }
        _declaredTotal ??= reportedTotal;
        int take = Math.Min(_maxItems - _items.Count, rawSlots.Count);
        for (var i = 0; i < take; i++) _items.Add(rawSlots[i]);
        ExpectedOffset = (int)end;

        if (take != rawSlots.Count || (_items.Count >= _maxItems && nextOffset != null))
            _status = SpotifyReadStatus.Truncated;
        else if (nextOffset == null)
        {
            if (_declaredTotal != null && _declaredTotal != end)
            {
                Fail(SpotifyReadProblem.InvalidResponse);
                return false;
            }
            _declaredTotal ??= (int)end;
            _status = SpotifyReadStatus.Complete;
        }
        return true;
    }

    public void Fail(SpotifyReadProblem problem, DateTimeOffset? retryAfter = null)
    {
        if (IsFinished) return;
        _problem = problem == SpotifyReadProblem.None ? SpotifyReadProblem.Unavailable : problem;
        _retryAfter = retryAfter;
        _status = _items.Count > 0 ? SpotifyReadStatus.Partial : SpotifyReadStatus.Unavailable;
    }

    public SpotifyCollection<T> ToCollection() =>
        new(_status == SpotifyReadStatus.NotRequested && ExpectedOffset != 0 ? SpotifyReadStatus.Partial : _status,
            Array.AsReadOnly(_items.ToArray()), _declaredTotal, _problem, _retryAfter);
}
