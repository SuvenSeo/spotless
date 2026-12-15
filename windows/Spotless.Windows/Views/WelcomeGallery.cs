using Microsoft.UI.Input;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Hosting;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Animation;
using Windows.Foundation;
using Windows.System;
using Windows.UI.Core;

namespace Spotless.Windows;

public sealed partial class MainWindow
{
    private sealed record WelcomeCover(string File, string Title, string Artist, string Credit, string Tint,
        string Source, string License = "by");

    private static readonly WelcomeCover[] WelcomeCovers =
    [
        new("amor", "Amor Sem Igual", "New Feel", "Newsenscao", "#407F83", "New_Feel_-_Amor_Sem_Igual.png"),
        new("ellia", "Тим, кого це може стосуватися", "Éllia", "Tim Obsession", "#294D67",
            "%C3%89llia_album_Cover_(%D0%A2%D0%B8%D0%BC,_%D0%BA%D0%BE%D0%B3%D0%BE_%D1%86%D0%B5_%D0%BC%D0%BE%D0%B6%D0%B5_%D1%81%D1%82%D0%BE%D1%81%D1%83%D0%B2%D0%B0%D1%82%D0%B8%D1%81%D1%8F).jpg"),
        new("cutting", "Cutting Loose", "Jaimin", "Visal A Chattopadhyay / Bubka 95", "#B98661", "Cutting_Loose_-_Album_Cover.png"),
        new("sandstone", "Sandstone", "", "Chcacioppo / photo by Frank Schulenburg", "#756F55", "Sandstone_album_cover.png", "by-sa"),
        new("heavy", "Heavy Metal", "Peter Weatherall & Aki Streeter", "Peter Weatherall & Aki Streeter", "#82766A",
            "Peter-weatherall-aki-streeter-heavy-metal-album-cover-2026.jpg", "by-sa")
    ];

    private int _welcomeGallerySelection = 2;

    private static int GallerySlot(int index, int selection) => (index - selection + 7) % 5 - 2;

    private FrameworkElement WelcomePearlFan(Grid? wash, out Viewbox? viewport)
    {
        var section = Ui.VStack(5);
        viewport = null;
        var highContrast = Ui.HighContrast;
        var fan = new Canvas { Width = 1168, Height = 419, Background = Ui.Brush("#00FFFFFF") };
        var glassWash = new Border { IsHitTestVisible = false };
        var oldWash = new Border { IsHitTestVisible = false };
        if (wash != null)
        {
            wash.Children.Add(new Grid { Background = PearlGlow(.02, .43, .66, .78, "#91FBE1BD") });
            wash.Children.Add(new Grid { Background = PearlGlow(.97, .45, .63, .79, "#54687591") });
            wash.Children.Add(oldWash);
            wash.Children.Add(glassWash);
        }

        const double size = 355;
        var cards = new Button[WelcomeCovers.Length];
        var transforms = new CompositeTransform[WelcomeCovers.Length];
        var caption = new HyperlinkButton
        {
            HorizontalAlignment = HorizontalAlignment.Center, HorizontalContentAlignment = HorizontalAlignment.Center,
            Padding = new Thickness(2, 5, 2, 5), MinHeight = 44
        };
        var name = Ui.Text("", 13, "#393237", bold: true, wrap: true);
        name.TextAlignment = TextAlignment.Center;
        if (highContrast) name.Foreground = WelcomeSystemBrush(global::Windows.UI.ViewManagement.UIColorType.Foreground, "#FFFFFF");
        caption.Content = name;
        AutomationProperties.SetAutomationId(caption, "SpotlessWelcomeCoverCredit");
        AutomationProperties.SetLiveSetting(name, AutomationLiveSetting.Polite);
        bool suppressClick = false;
        Storyboard? travel = null;
        if (!highContrast)
        {
            fan.Children.Add(new Border { Width = fan.Width, Height = fan.Height, Background = PearlGlow(.5, .80, .48, .22, "#70453129"), IsHitTestVisible = false });
            for (int i = 0; i < WelcomeCovers.Length; i++)
            {
                int index = i;
                var record = WelcomeCovers[i];
                var picture = Ui.Artwork(Path.Combine(AppContext.BaseDirectory, "Assets", "Welcome", record.File + ".jpg"),
                    size - 14, 25);
                picture.IsHitTestVisible = false;
                var card = Ui.Action(record.Title + (record.Artist.Length == 0 ? "" : ", " + record.Artist),
                    picture, radius: 33, edge: "#F3FFF9F5", padding: new Thickness(6));
                card.Width = card.Height = size;
                Canvas.SetLeft(card, (fan.Width - size) / 2);
                Canvas.SetTop(card, 12);
                card.RenderTransformOrigin = new Point(.5, .5);
                card.Background = Ui.Gradient(new Point(.12, 0), new Point(.88, 1),
                    ("#FFFFFFFF", 0), ("#85FFF9F7", .52), ("#60FFFAF6", .78), ("#D4FFFFFF", 1));
                card.Resources["ButtonBorderBrushPointerOver"] = Ui.Brush("#DEFFFBF5");
                card.Resources["ButtonBorderBrushPressed"] = Ui.Brush("#AAF9E4D7");
                transforms[i] = new CompositeTransform();
                card.RenderTransform = transforms[i];
                card.CanDrag = false;
                AutomationProperties.SetAutomationId(card, "SpotlessWelcomeCover" + i);
                card.AddHandler(UIElement.PointerPressedEvent, new PointerEventHandler((_, _) => suppressClick = false), true);
                card.Click += (_, _) => { if (!suppressClick) Select(index); };
                card.KeyDown += (_, e) =>
                {
                    if ((e.Key != VirtualKey.Left && e.Key != VirtualKey.Right) ||
                        IsKeyDown(VirtualKey.Control) || IsKeyDown(VirtualKey.Menu) ||
                        IsKeyDown(VirtualKey.LeftWindows) || IsKeyDown(VirtualKey.RightWindows)) return;
                    Select(_welcomeGallerySelection + (e.Key == VirtualKey.Left ? -1 : 1));
                    cards[_welcomeGallerySelection].Focus(FocusState.Keyboard);
                    e.Handled = true;
                };
                cards[i] = card;
                fan.Children.Add(card);
            }
            viewport = new Viewbox
            {
                Child = fan, Stretch = Stretch.Uniform, StretchDirection = StretchDirection.DownOnly,
                MaxWidth = 1168, HorizontalAlignment = HorizontalAlignment.Center
            };
            section.Children.Add(viewport);
        }

        var line = Ui.Grid(Ui.Px(44), Ui.Star, Ui.Px(44));
        line.Width = double.NaN;
        line.MaxWidth = 510;
        line.HorizontalAlignment = HorizontalAlignment.Stretch;
        line.ColumnSpacing = 8;
        var previous = Ui.Action("Previous album cover", Ui.Icon("back", "#352B30", 18), () =>
            Select(_welcomeGallerySelection - 1), radius: 22);
        var next = Ui.Action("Next album cover", Ui.Icon("forward", "#352B30", 18), () =>
            Select(_welcomeGallerySelection + 1), radius: 22);
        previous.MinHeight = next.MinHeight = 44;
        previous.MinWidth = next.MinWidth = 44;
        if (highContrast)
        {
            previous.Content = "‹";
            next.Content = "›";
        }
        AutomationProperties.SetAutomationId(previous, "SpotlessWelcomePreviousCover");
        AutomationProperties.SetAutomationId(next, "SpotlessWelcomeNextCover");
        Ui.Put(line, previous);
        Ui.Put(line, next, 2);
        Ui.Put(line, caption, 1);
        section.Children.Add(line);

        // Let mouse drag and touch use the same release threshold; the strip
        // uses X only so a vertical gesture is still available to the page.
        if (!highContrast)
        {
            fan.ManipulationMode = ManipulationModes.TranslateX | ManipulationModes.System;
            fan.ManipulationStarted += (_, _) => suppressClick = false;
            fan.ManipulationDelta += (_, e) => suppressClick |= Math.Abs(e.Cumulative.Translation.X) >= 36;
            fan.ManipulationCompleted += (_, e) =>
            {
                double x = e.Cumulative.Translation.X;
                if (Math.Abs(x) >= 36)
                {
                    suppressClick = true;
                    Select(_welcomeGallerySelection + (x > 0 ? -1 : 1));
                }
                // Always clear suppression, including a drag out and back.
                // Arrow buttons and keyboard input never honor this flag.
                if (suppressClick && !DispatcherQueue.TryEnqueue(
                    Microsoft.UI.Dispatching.DispatcherQueuePriority.Low, () => suppressClick = false))
                    suppressClick = false;
            };
        }

        static bool IsKeyDown(VirtualKey key) =>
            (InputKeyboardSource.GetKeyStateForCurrentThread(key) & CoreVirtualKeyStates.Down) != 0;

        void Select(int index)
        {
            int n = (index + WelcomeCovers.Length) % WelcomeCovers.Length;
            if (n == _welcomeGallerySelection) return;
            int old = _welcomeGallerySelection;
            _welcomeGallerySelection = n;
            Draw(old, Ui.Motion && !highContrast);
        }

        void Draw(int old, bool animate)
        {
            var selected = WelcomeCovers[_welcomeGallerySelection];
            string album = selected.Title + (selected.Artist.Length == 0 ? "" : " · " + selected.Artist);
            name.Text = album;
            AutomationProperties.SetName(caption, album + ". Artwork by " + selected.Credit + ". Open source and license.");
            caption.NavigateUri = new Uri("https://commons.wikimedia.org/wiki/File:" + selected.Source);
            ToolTipService.SetToolTip(caption, $"Art: {selected.Credit} · CC {selected.License.ToUpperInvariant()} 4.0 · View credits");

            if (highContrast) return;
            var starts = transforms.Select(t => (t.TranslateX, t.TranslateY, t.Rotation, t.ScaleX)).ToArray();
            travel?.Stop();
            travel = animate ? new Storyboard() : null;
            var ease = new CubicEase { EasingMode = EasingMode.EaseOut };
            for (int i = 0; i < cards.Length; i++)
            {
                int slot = GallerySlot(i, _welcomeGallerySelection);
                int rank = Math.Abs(slot);
                var t = transforms[i];
                double scale = rank == 0 ? 1 : rank == 1 ? .94 : .82;
                double x = (slot < 0 ? -1 : 1) * (rank == 0 ? 0 : rank == 1 ? 215 : 395);
                double y = rank == 0 ? 1 : rank == 1 ? 22 : 57;
                double angle = (slot < 0 ? -1 : 1) * (rank == 0 ? 0 : rank == 1 ? 7 : 13);
                var (x0, y0, angle0, scale0) = starts[i];
                t.TranslateX = x; t.TranslateY = y; t.ScaleX = t.ScaleY = scale; t.Rotation = angle;
                Canvas.SetZIndex(cards[i], 4 - rank);
                cards[i].IsTabStop = rank == 0;
                AutomationProperties.SetItemStatus(cards[i], rank == 0 ? "Selected" : "");
                // Don't fly a wrapped rear card across the primary cover.
                if (travel == null || Math.Abs(slot - GallerySlot(i, old)) > 2) continue;
                Add(t, nameof(t.TranslateX), x0, x);
                Add(t, nameof(t.TranslateY), y0, y);
                Add(t, nameof(t.ScaleX), scale0, scale);
                Add(t, nameof(t.ScaleY), scale0, scale);
                Add(t, nameof(t.Rotation), angle0, angle);
            }
            travel?.Begin();

            if (wash != null)
            {
                var visual = ElementCompositionPreview.GetElementVisual(glassWash);
                var oldVisual = ElementCompositionPreview.GetElementVisual(oldWash);
                visual.StopAnimation("Opacity");
                oldVisual.StopAnimation("Opacity");
                oldWash.Background = glassWash.Background;
                glassWash.Background = PearlGlow(.51, .31, .51, .70, "#82" + selected.Tint[1..]);
                visual.Opacity = 1;
                oldVisual.Opacity = 0;
                if (animate)
                {
                    var fade = visual.Compositor.CreateScalarKeyFrameAnimation();
                    fade.InsertKeyFrame(0, 0);
                    fade.InsertKeyFrame(1, 1);
                    fade.Duration = TimeSpan.FromMilliseconds(320);
                    visual.StartAnimation("Opacity", fade);
                    var outFade = oldVisual.Compositor.CreateScalarKeyFrameAnimation();
                    outFade.InsertKeyFrame(0, 1);
                    outFade.InsertKeyFrame(1, 0);
                    outFade.Duration = fade.Duration;
                    oldVisual.StartAnimation("Opacity", outFade);
                }
            }

            void Add(CompositeTransform target, string property, double from, double to)
            {
                if (Math.Abs(to - from) < .01) return;
                var animation = new DoubleAnimation
                {
                    From = from, To = to, Duration = new Duration(TimeSpan.FromMilliseconds(290)),
                    EasingFunction = ease, FillBehavior = FillBehavior.Stop, EnableDependentAnimation = true
                };
                Storyboard.SetTarget(animation, target);
                Storyboard.SetTargetProperty(animation, property);
                travel!.Children.Add(animation);
            }
        }

        Draw(_welcomeGallerySelection, false);
        section.Unloaded += (_, _) => travel?.Stop();
        return section;
    }
}
