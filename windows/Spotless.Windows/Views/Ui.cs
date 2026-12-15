using System;
using System.Collections.Generic;
using System.Numerics;
using System.IO;
using Microsoft.UI;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Markup;
using Microsoft.UI.Xaml.Hosting;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Microsoft.UI.Xaml.Shapes;
using Windows.Foundation;
using Windows.UI;
using Windows.UI.Text;
using ShapePath = Microsoft.UI.Xaml.Shapes.Path;
using FilePath = System.IO.Path;

namespace Spotless.Windows;

internal static class Ui
{
    public const string Paper = "#FBFAF8", Ink = "#191819", Muted = "#675F62", Fine = "#E8E4E0",
        White = "#FFFFFF", RailText = "#F1EFF1", RailSub = "#C3BCC2", Green = "#1ED760", Dark = "#29252C";
    internal static readonly FontFamily BodyFont = new("ms-appx:///Assets/Ui/plus_jakarta_sans.ttf#Plus Jakarta Sans");
    internal static readonly FontFamily DisplayFont = new("ms-appx:///Assets/Ui/cal_sans.ttf#Cal Sans");
    internal static readonly GridLength Star = new(1, GridUnitType.Star), Auto = GridLength.Auto;
    private static readonly Dictionary<string,SolidColorBrush> Brushes=new(StringComparer.OrdinalIgnoreCase);
    private static readonly Dictionary<(string File,int Width,long Version),WeakReference<BitmapImage>> CoverCache=new();
    private static bool _highContrast, _motion=true;
    internal static bool HighContrast
    {
        get=>ButtonMotion.SystemContrast??_highContrast;
        set{_highContrast=value;ButtonMotion.PolicyChanged();}
    }
    internal static bool Motion
    {
        get=>_motion;
        set{if(_motion==value)return;_motion=value;ButtonMotion.PolicyChanged();}
    }

    public static Color C(string hex)
    {
        var s = hex.TrimStart('#');
        byte B(int at) => byte.Parse(s.AsSpan(at, 2), System.Globalization.NumberStyles.HexNumber);
        return s.Length == 8 ? Color.FromArgb(B(0), B(2), B(4), B(6)) : Color.FromArgb(255, B(0), B(2), B(4));
    }
    public static SolidColorBrush Brush(string hex)
    {
        if(Brushes.TryGetValue(hex,out var brush))return brush;
        brush=new(C(hex));if(Brushes.Count<256)Brushes[hex]=brush;
        return brush;
    }
    public static SolidColorBrush Brush(Color c) => new(c);
    public static Color Mix(Color a, Color b, double p) => Color.FromArgb(255, (byte)(a.R+(b.R-a.R)*p),
        (byte)(a.G+(b.G-a.G)*p), (byte)(a.B+(b.B-a.B)*p));
    public static LinearGradientBrush Gradient(Point start, Point end, params (string cl, double at)[] stops)
    {
        var b = new LinearGradientBrush { StartPoint = start, EndPoint = end };
        foreach (var (cl, at) in stops) b.GradientStops.Add(new GradientStop { Color=C(cl), Offset=at });
        return b;
    }
    public static LinearGradientBrush Gradient(params (string cl, double at)[] stops) => Gradient(new(0,0), new(1,1), stops);
    public static LinearGradientBrush ArtGradient(Color c, bool rose = false)
    {
        var g = new LinearGradientBrush { StartPoint = new(0,0), EndPoint = new(0.82,1) };
        var black = C(rose ? "#290F28" : "#181015");
        var light = Mix(c, C(rose ? "#9775A9" : "#DE9348"), .28);
        g.GradientStops.Add(new GradientStop { Color=Mix(light, black, .18), Offset=0 });
        g.GradientStops.Add(new GradientStop { Color=Mix(c, black, .49), Offset=.48 });
        g.GradientStops.Add(new GradientStop { Color=Mix(c, black, .89), Offset=1 });
        return g;
    }
    public static Grid Grid(params GridLength[] cols)
    {
        var g = new Grid();
        foreach (var c in cols) g.ColumnDefinitions.Add(new ColumnDefinition { Width=c });
        return g;
    }
    public static Grid Rows(params GridLength[] rows)
    {
        var g = new Grid();
        foreach (var r in rows) g.RowDefinitions.Add(new RowDefinition { Height=r });
        return g;
    }
    public static GridLength Px(double d) => new(d);
    public static void Put(Grid g, FrameworkElement f, int col=0, int row=0, int span=1)
    {
        Microsoft.UI.Xaml.Controls.Grid.SetColumn(f,col); Microsoft.UI.Xaml.Controls.Grid.SetRow(f,row);
        if (span > 1) Microsoft.UI.Xaml.Controls.Grid.SetColumnSpan(f,span);
        g.Children.Add(f);
    }
    public static StackPanel VStack(double gap=0) => new() { Spacing=gap };
    public static StackPanel HStack(double gap=0) => new() { Orientation=Orientation.Horizontal, Spacing=gap, VerticalAlignment=VerticalAlignment.Center };
    public static TextBlock Text(string text, double size=14, string ink=Ink, bool title=false, bool bold=false, bool wrap=false) =>
        new()
        {
            Text=text, FontSize=size, FontFamily=title ? DisplayFont : BodyFont, Foreground=Brush(ink),
            FontWeight=new FontWeight { Weight=(ushort)(bold ? 650 : 500) },
            TextWrapping=wrap ? TextWrapping.Wrap : TextWrapping.NoWrap, TextTrimming=TextTrimming.CharacterEllipsis,
            VerticalAlignment=VerticalAlignment.Center, CharacterSpacing=title ? -14 : -4
        };
    // Leave the foreground to the native dialog theme, including High Contrast.
    public static TextBlock DialogText(string text, bool title=false)
    {
        var block=Text(text,title?26:14,title:title,bold:title,wrap:true);
        block.ClearValue(TextBlock.ForegroundProperty);
        if(title)AutomationProperties.SetHeadingLevel(block,Microsoft.UI.Xaml.Automation.Peers.AutomationHeadingLevel.Level1);
        return block;
    }
    public static TextBlock Caption(string text, string ink=Muted) =>
        new() { Text=text.ToUpperInvariant(), Foreground=Brush(ink), FontFamily=BodyFont, FontSize=10,
                FontWeight=new FontWeight { Weight=700 }, CharacterSpacing=160, VerticalAlignment=VerticalAlignment.Center };
    public static Border Card(Brush b, double radius, UIElement? child=null, string? edge=null, Thickness pad=default)
    {
        var frame=new Border{Background=b, CornerRadius=new CornerRadius(radius), Child=child, Padding=pad,
            BorderThickness=edge is null?new Thickness(0):new Thickness(1),BorderBrush=edge is null?null:Brush(edge)};
        if(radius>0&&child is Panel {Background:not null})
        {
            Microsoft.UI.Composition.CompositionRoundedRectangleGeometry? shape=null;
            frame.SizeChanged+=(_,e)=>{
                if(e.NewSize.Width<=1||e.NewSize.Height<=1)return;
                if(shape is null)
                {
                    var v=ElementCompositionPreview.GetElementVisual(frame);
                    shape=v.Compositor.CreateRoundedRectangleGeometry();
                    shape.CornerRadius=new Vector2((float)radius);
                    v.Clip=v.Compositor.CreateGeometricClip(shape);
                }
                shape.Size=new Vector2((float)e.NewSize.Width,(float)e.NewSize.Height);
            };
        }
        return frame;
    }
    public static Border Line(string fill=Fine) => new() { Height=1, Background=Brush(fill) };
    public static ScrollViewer Scroll(UIElement content, bool horizontal=false) =>
        new() { Content=content,HorizontalContentAlignment=HorizontalAlignment.Stretch, HorizontalScrollBarVisibility=horizontal?ScrollBarVisibility.Auto:ScrollBarVisibility.Disabled,
            HorizontalScrollMode=horizontal?ScrollMode.Enabled:ScrollMode.Disabled,
            VerticalScrollMode=horizontal?ScrollMode.Disabled:ScrollMode.Enabled,
            VerticalScrollBarVisibility=horizontal?ScrollBarVisibility.Disabled:ScrollBarVisibility.Auto,
            ZoomMode=ZoomMode.Disabled };
    public static Button Action(string label, UIElement body, Action? run=null, string? bg=null, string? edge=null,
        double radius=20, Thickness? padding=null) =>
        MakeAction(label,body,run,bg,edge,radius,padding,ButtonFeel.Action);

    private static Button MakeAction(string label,UIElement body,Action? run,string? bg,string? edge,
        double radius,Thickness? padding,ButtonFeel feel)
    {
        var b = new Button
        {
            Content=body, FontFamily=BodyFont, Background=bg is null ? Brush("#00FFFFFF") : Brush(bg), Foreground=Brush(Ink),
            Padding=padding?? new Thickness(8), BorderThickness=edge is null?new Thickness(0):new Thickness(1),
            BorderBrush=edge is null?null:Brush(edge), CornerRadius=new CornerRadius(radius), MinHeight=32,
            MinWidth=32, HorizontalContentAlignment=HorizontalAlignment.Center, VerticalContentAlignment=VerticalAlignment.Center
        };
        AutomationProperties.SetName(b,label);
        if (run != null) b.Click += (_,_) => run();
        ButtonMotion.Attach(b,feel);
        return b;
    }
    public static Button IconButton(string icon, string label, Action? run=null, string ink=Ink,
        string? bg=null, double size=38, string? edge=null)
    {
        var b=MakeAction(label,Icon(icon,ink,20),run,bg,edge,size/2,new Thickness(0),ButtonFeel.Icon);
        b.Width=size;b.Height=size;
        SetTooltip(b,label);
        return b;
    }
    public static void SetTooltip(DependencyObject target,string text)
    {
        if(ToolTipService.GetToolTip(target) is ToolTip hint)
        {
            if(!string.Equals(hint.Content as string,text,StringComparison.Ordinal))hint.Content=text;
            return;
        }
        ToolTipService.SetToolTip(target,new ToolTip{Content=text,FontFamily=BodyFont});
    }
    public static Button Pill(string label, string icon, Action run, bool light = false, bool outline = false)
    {
        var color=light&&!outline ? Ink : White;
        var h=HStack(8); if(icon.Length>0)h.Children.Add(Icon(icon,color,15));
        h.Children.Add(Text(label,13,color,bold:true));
        var b=MakeAction(label,h,run,light&&!outline?Paper:outline?"#25FFFFFF":Dark,outline?"#55FFFFFF":null,24,new Thickness(17,0,17,0),ButtonFeel.Pill);
        b.Height=43; return b;
    }
    public static FrameworkElement Artwork(string? path,double size=0,double radius=16,string? alt=null,bool large=false)
    {
        var g = new Grid();
        var fallback=Card(Gradient(("#423746",0),("#252027",.53),("#172425",1)),radius);
        var note=Icon("disc","#8CFFFFFF", size<=0?52:Math.Clamp(size*.36,14,58));
        note.HorizontalAlignment=HorizontalAlignment.Center;note.VerticalAlignment=VerticalAlignment.Center;
        fallback.Child=note;g.Children.Add(fallback);
        if (!string.IsNullOrWhiteSpace(path))
        {
            try
            {
                var uri = path.StartsWith("ms-appx:",StringComparison.Ordinal) ? new Uri(path) : new Uri(FilePath.GetFullPath(path));
                long version=0;
                if(uri.Scheme=="file")
                {
                    if(!Spotless.Core.LocalFiles.TryFile(path,out var file,16_000_000))return Size(g,size,alt);
                    version=file.LastWriteTimeUtc.Ticks;
                }
                int width=large?960:size==0?512:(int)Math.Clamp(size*1.8,64,640);
                var key=(path,width,version);
                if(!CoverCache.TryGetValue(key,out var weak)||!weak.TryGetTarget(out var bitmap))
                {
                    bitmap=new BitmapImage{DecodePixelWidth=width,UriSource=uri};
                    if(CoverCache.Count>=512)CoverCache.Clear();
                    CoverCache[key]=new WeakReference<BitmapImage>(bitmap);
                }
                var tile=Card(new ImageBrush { ImageSource=bitmap, Stretch=Stretch.UniformToFill },radius);
                g.Children.Add(tile);
            }
            catch (Exception e) when (e is ArgumentException or IOException or System.Runtime.InteropServices.COMException) { }
        }
        return Size(g,size,alt);
    }
    private static FrameworkElement Size(Grid g,double n,string? alt)
    {
        if(n>0){g.Width=n;g.Height=n;}
        if(alt!=null) AutomationProperties.SetName(g,alt);
        return g;
    }
    public static FrameworkElement Icon(string name,string fill=Ink,double size=20)
    {
        if (!Paths.TryGetValue(name, out var d)) d=Paths["dots"];
        // In WinUI geometry stays owned by its original Path. Reusing Path.Data
        // on a second control throws E_INVALIDARG; keep the freshly parsed Path.
        var glyph=(ShapePath)XamlReader.Load("<Path xmlns='http://schemas.microsoft.com/winfx/2006/xaml/presentation' Data='"+d+"' />");
        glyph.Stroke=Brush(fill); glyph.StrokeLineJoin=PenLineJoin.Round;glyph.StrokeStartLineCap=PenLineCap.Round;
        glyph.StrokeEndLineCap=PenLineCap.Round;glyph.StrokeThickness=name is "dots" or "pause"?3.2:1.75;
        glyph.Stretch=Stretch.None;
        if(name is "play" or "pause" or "previous" or "next" or "saved") glyph.Fill=Brush(fill);
        var rect = new Canvas { Width=24, Height=24, IsHitTestVisible=false };
        rect.Children.Add(glyph);
        return new Viewbox { Width=size,Height=size,Stretch=Stretch.Uniform,Child=rect };
    }
    private static readonly Dictionary<string,string> Paths = new()
    {
        ["home"]="M3 11 L12 4 L21 11 L21 20 L15 20 L15 14 L9 14 L9 20 L3 20 Z",
        ["search"]="M16 16 L21 21 M17 10 A7 7 0 1 1 3 10 A7 7 0 0 1 17 10 Z",
        ["library"]="M4 5 H7 V20 H4 Z M10 5 H13 V20 H10 Z M17 6 L21 19",
        ["heart"]="M12 20 L4.5 12.3 A4.6 4.6 0 0 1 12 7.3 A4.6 4.6 0 0 1 19.5 12.3 Z",
        ["saved"]="M12 20 L4.5 12.3 A4.6 4.6 0 0 1 12 7.3 A4.6 4.6 0 0 1 19.5 12.3 Z",
        ["download"]="M12 3 V16 M7 11 L12 16 L17 11 M4 19 V21 H20 V19",
        ["back"]="M15 5 L8 12 L15 19",["forward"]="M9 5 L16 12 L9 19",
        ["dots"]="M5 12 L5.01 12 M12 12 L12.01 12 M19 12 L19.01 12",["queue"]="M3 6 H21 M3 12 H21 M3 18 H14",
        ["shuffle"]="M3 6 H6 C10 6 13 18 18 18 H21 M18 15 L21 18 L18 21 M3 18 H6 C8 18 9 16 10 15 M14 9 C15 7 16 6 18 6 H21 M18 3 L21 6 L18 9",
        ["repeat"]="M4 11 V7 H19 L16 4 M19 7 L16 10 M20 13 V17 H5 L8 20 M5 17 L8 14",
        ["speaker"]="M4 9 H8 L13 5 V19 L8 15 H4 Z M16 8 A6 6 0 0 1 16 16 M18 6 A9 9 0 0 1 18 18",
        ["mute"]="M4 9 H8 L13 5 V19 L8 15 H4 Z M16 9 L21 15 M16 15 L21 9",
        ["screen"]="M4 5 H20 V19 H4 Z M14 13 H20 V19 H14 Z",
        ["play"]="M8 5 L8 19 L20 12 Z",["pause"]="M8 5 V19 M16 5 V19",
        ["previous"]="M6 5 V19 M18 5 L7 12 L18 19 Z",["next"]="M18 5 V19 M6 5 L17 12 L6 19 Z",
        ["expand"]="M8 4 H4 V8 M16 4 H20 V8 M4 16 V20 H8 M16 20 H20 V16",
        ["collapse"]="M4 8 H8 V4 M16 4 V8 H20 M4 16 H8 V20 M16 20 V16 H20",
        ["lyrics"]="M5 4 H19 Q21 4 21 6 V15 Q21 17 19 17 H12 L7 20 V17 H5 Q3 17 3 15 V6 Q3 4 5 4 Z M8 12 L9 9 M14 12 L15 9",
        ["disc"]="M12 2.5 A9.5 9.5 0 1 0 12 21.5 A9.5 9.5 0 0 0 12 2.5 Z M12 9 A3 3 0 1 0 12 15 A3 3 0 0 0 12 9 Z M6 11 L7 9 L9 7 M15 17 L17 15 L18 13",
        ["artist"]="M12 4 A4 4 0 1 0 12 12 A4 4 0 0 0 12 4 Z M4 20 C4 12 20 12 20 20",
        ["clock"]="M12 6 V12 L16 14 M21 12 A9 9 0 1 1 3 12 A9 9 0 0 1 21 12 Z",
        ["wave"]="M3 10 V14 M7.5 6 V18 M12 3 V21 M16.5 7 V17 M21 9 V15",
        ["add"]="M12 5 V19 M5 12 H19",["up"]="M7 14 L12 9 L17 14",["down"]="M7 9 L12 14 L17 9",
        ["settings"]="M4 6 H10 M14 6 H20 M4 12 H6 M10 12 H20 M4 18 H14 M18 18 H20 M10 6 A2 2 0 1 0 14 6 A2 2 0 0 0 10 6 Z M6 12 A2 2 0 1 0 10 12 A2 2 0 0 0 6 12 Z M14 18 A2 2 0 1 0 18 18 A2 2 0 0 0 14 18 Z",
        ["tick"]="M5 12 L9 16 L19 6",["close"]="M6 6 L18 18 M18 6 L6 18",
        ["folder"]="M3 7 V18 Q3 20 5 20 H19 Q21 20 21 18 V9 Q21 7 19 7 H12 L10 4 H5 Q3 4 3 7 Z M3 10 H21",
        ["grip"]="M4 9 H20 M4 15 H20",["sort"]="M4 5 H20 M4 12 H15 M4 19 H10",
        ["history"]="M4 6 V11 H9 M4 10 A8.5 8.5 0 1 1 5 17 M12 8 V13 L15 15",
        ["file"]="M6 3 H14 L19 8 V21 H6 Z M14 3 V8 H19 M9 13 H16 M9 17 H16",
        ["minus"]="M5 12 H19"
    };
}
