using Microsoft.UI.Xaml;
using Spotless.Core;
using global::Windows.Storage.Pickers;
using global::WinRT.Interop;

namespace Spotless.Windows.Playback;

/// <summary>Desktop pickers owned by the calling WinUI HWND. No broad library grant.</summary>
public static class LocalMediaPicker
{
    private static int _open;

    public static async Task<string?> PickFolderAsync(Window owner)
    {
        if (Interlocked.Exchange(ref _open, 1) != 0) return null;
        try
        {
            var picker = new FolderPicker();
            InitializeWithWindow.Initialize(picker, WindowNative.GetWindowHandle(owner));
            picker.SuggestedStartLocation = PickerLocationId.MusicLibrary;
            picker.FileTypeFilter.Add("*");
            var directory = await picker.PickSingleFolderAsync();
            return LocalPath(directory?.Path);
        }
        catch (OperationCanceledException) { return null; }
        finally { Interlocked.Exchange(ref _open, 0); }
    }

    public static async Task<string[]> PickFilesAsync(Window owner)
    {
        if (Interlocked.Exchange(ref _open, 1) != 0) return [];
        try
        {
            var picker = FilePicker(owner, LibraryScanner.Extensions);
            var files = await picker.PickMultipleFilesAsync();
            return files == null ? [] : files
                .Select(file => LocalPath(file.Path))
                .OfType<string>()
                .Distinct(StringComparer.OrdinalIgnoreCase)
                .ToArray();
        }
        catch (OperationCanceledException) { return []; }
        finally { Interlocked.Exchange(ref _open, 0); }
    }

    public static async Task<string?> PickLyricsAsync(Window owner)
    {
        if (Interlocked.Exchange(ref _open, 1) != 0) return null;
        try
        {
            var picker = FilePicker(owner, [".lrc", ".txt"]);
            var file = await picker.PickSingleFileAsync();
            return LocalPath(file?.Path);
        }
        catch (OperationCanceledException) { return null; }
        finally { Interlocked.Exchange(ref _open, 0); }
    }

    private static FileOpenPicker FilePicker(Window owner, IEnumerable<string> filters)
    {
        var picker = new FileOpenPicker();
        InitializeWithWindow.Initialize(picker, WindowNative.GetWindowHandle(owner));
        picker.SuggestedStartLocation = PickerLocationId.MusicLibrary;
        foreach (var filter in filters) picker.FileTypeFilter.Add(filter);
        return picker;
    }

    internal static string? LocalPath(string? path)
    {
        if (string.IsNullOrWhiteSpace(path)) return null;
        if (!LocalFiles.IsLocalPath(path))
            throw new NotSupportedException("Choose music saved on a local drive.");
        return Path.GetFullPath(path);
    }
}
