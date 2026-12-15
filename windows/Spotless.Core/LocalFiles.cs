namespace Spotless.Core;

/// <summary>
/// Only files selected from local volumes. Do not resolve links, recurse through
/// reparse points, trigger downloads of cloud placeholders or interpret a URL as a path.
/// </summary>
public static class LocalFiles
{
    public static bool IsFileError(Exception error) =>
        error is IOException or UnauthorizedAccessException or NotSupportedException or ArgumentException
            or System.Security.SecurityException;

    public static bool IsLocalPath(string path)
    {
        if (string.IsNullOrWhiteSpace(path) || !Path.IsPathFullyQualified(path)
            || path.StartsWith(@"\\", StringComparison.Ordinal)
            || path.StartsWith("//", StringComparison.Ordinal)) return false;
        if (!OperatingSystem.IsWindows()) return true;
        // Device namespace, drive-relative paths, UNC and alternate data streams
        // aren't valid imports. A mapped network drive isn't a local drive.
        if (path.Length < 3 || !char.IsAsciiLetter(path[0]) || path[1] != ':'
            || path.AsSpan(2).Contains(':')) return false;
        return new DriveInfo(path[..3]).DriveType is DriveType.Fixed or DriveType.Removable or DriveType.CDRom or DriveType.Ram;
    }

    public static bool IsOrdinary(FileSystemInfo item) =>
        (item.Attributes & (FileAttributes.ReparsePoint | FileAttributes.Offline | FileAttributes.Device
            | (FileAttributes)0x00040000 /* recall on open */ | (FileAttributes)0x00400000 /* recall on access */)) == 0;

    public static bool SafeParents(DirectoryInfo? directory)
    {
        var chain = new Stack<DirectoryInfo>();
        for (; directory != null; directory = directory.Parent) chain.Push(directory);
        while (chain.TryPop(out var parent))
            if (!IsOrdinary(parent)) return false;
        return true;
    }

    public static bool TryFile(string path, out FileInfo file, long maxBytes = long.MaxValue)
    {
        file = null!;
        try
        {
            if (!IsLocalPath(path)) return false;
            var candidate = new FileInfo(path);
            if (!SafeParents(candidate.Directory) || !OrdinaryFile(candidate, maxBytes)) return false;
            file = candidate;
            return true;
        }
        catch (Exception error) when (IsFileError(error)) { return false; }
    }

    public static bool OrdinaryFile(FileInfo file, long maxBytes = long.MaxValue) =>
        file.Exists && IsOrdinary(file) && file.Length > 0 && file.Length <= maxBytes;
}
