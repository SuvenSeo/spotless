using System.IO;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Automation.Peers;
using System.Windows.Automation.Provider;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using RoomDial;
using static Fixture;

internal static class WindowTests
{
    private static int _checks;
    private static void Check(bool pass,string name){if(!pass)throw new Exception("Failed: "+name);++_checks;}
    [STAThread]
    public static int Main()
    {
        var application=new Application { ShutdownMode=ShutdownMode.OnExplicitShutdown };
        application.Startup+=async (_,_)=>{
            try
            {
                await Exercise();
                Console.WriteLine($"PASS — {_checks} actual Windows controls/layout checks against a synthetic loopback session. No live authentication or audio.");
                application.Shutdown(0);
            }
            catch(Exception error) {Console.Error.WriteLine(error); application.Shutdown(1);}
        };
        return application.Run();
    }
    private static async Task Exercise()
    {
        var locked=new ReceiverWindow();locked.Show();locked.UpdateLayout();
        Check(!Find<Button>(locked,"Connect").IsEnabled,"default build has no connectivity without approved attribution");
        Check(Find<TextBlock>(locked,"Notice").Text.Contains("off"),"default build explains gate");
        locked.Close();
        using var peer=new Fixture();
        int loads=0;
        var synthetic=TestImage();
        var window=new ReceiverWindow(s=>s.ConnectAsync(peer.Port),async (url,cancel)=>{
            ++loads;await Task.Delay(35,cancel);Check(url==Art,"fixture URL");return synthetic;
        },synthetic,true);
        window.Show();window.UpdateLayout();
        var shift=Find<Button>(window,"Toggle");
        var next=Find<Button>(window,"Next");
        var status=Find<TextBlock>(window,"Status");
        var heading=Find<TextBlock>(window,"Title");
        var input=Find<TextBox>(window,"Link");
        var art=Find<Image>(window,"Cover");
        var start=Find<Button>(window,"Connect");
        var play=Find<Button>(window,"PlayLink");
        var queue=Find<Button>(window,"Queue");
        var seek=Find<Slider>(window,"Seek");
        Check(!peer.Pending&&!next.IsEnabled&&!input.IsEnabled,"opening never connects");
        Invoke(start);await peer.Accept();await peer.Send(Logout);
        await Wait(()=>status.Text=="Pair in Spotify","waiting for the user");
        Check(!shift.IsEnabled && !next.IsEnabled && !seek.IsEnabled,"not paired");
        await peer.Send(Auth);await peer.Expect("get_state");
        await peer.Send(State(),fragment:true);
        await Wait(()=>shift.IsEnabled&&next.IsEnabled&&seek.IsEnabled,"active with cover");
        Check(shift.Content.ToString()=="Pause"&&art.Source==synthetic&&heading.Text=="Synthetic song","track details");
        Check(loads==1&&Find<Button>(window,"OpenSpotify").Visibility==Visibility.Visible,"artwork & link");
        Check(!play.IsEnabled && !queue.IsEnabled,"empty link disables both actions");
        if(!SystemParameters.HighContrast)
        {
            Check(play.Foreground is SolidColorBrush off && off.Color.R<130 && off.Color.G<130 && off.Color.B<130,"legible disabled primary label");
            Check(play.Foreground==queue.Foreground,"disabled actions use one consistent ink");
        }
        Save(window,"active");
        Invoke(shift);await peer.Expect("pause");await peer.Send(Ack);
        await Wait(()=>Find<TextBlock>(window,"Notice").Text.Contains("Waiting for playback"),"ack feedback");
        Check(status.Text=="Playing","ACK is not reported as paused");
        await peer.Send("""{"type":"playback_changed","status":"paused"}""");
        await peer.Expect("get_state");await peer.Send(State("paused"));
        await Wait(()=>shift.IsEnabled&&shift.Content.ToString()=="Play","pause confirmed");
        input.Text="https://elsewhere.example/track/"+Id;
        Check(!queue.IsEnabled&&!play.IsEnabled,"reject unsupported link");
        input.Text="https://open.spotify.com/playlist/"+Id+"?si=test";
        Check(play.IsEnabled&&!queue.IsEnabled,"playlist play only");
        Invoke(play);
        Check((await peer.Expect("play")).GetProperty("uri").GetString()==SampleList,"playlist selection");
        await peer.Send(State("paused"));
        input.Text=SampleTrack;
        await Wait(()=>queue.IsEnabled,"queue enabled");
        Invoke(queue);Check((await peer.Expect("add_to_queue")).GetProperty("uri").GetString()==SampleTrack,"track enters Soloist queue");
        await peer.Send(Queue);
        await Wait(()=>next.IsEnabled,"next enabled");Invoke(next);await peer.Expect("skip_next");
        await peer.Send(State(kind:"ad"));
        await Wait(()=>status.Text=="Controls unavailable","restrictions");
        Check(!next.IsEnabled&&!shift.IsEnabled&&!seek.IsEnabled&&art.Source==null,"no ad controls");
        await peer.Send(Inactive);
        var activate=Find<Button>(window,"Activate");
        await Wait(()=>activate.IsEnabled,"manual takeover is available");
        Check(!shift.IsEnabled&&!next.IsEnabled&&input.Text=="","inactive device clears selection");
        Invoke(activate);await peer.Expect("activate");
        await peer.Send(Auth);await peer.Expect("get_state");await peer.Send(State("paused",name:new string('Q',160)));
        await Wait(()=>play.IsEnabled==false&&heading.Text.Length==160&&shift.IsEnabled,"resumed");
        foreach(var (width,height) in new[]{(360,385),(520,640),(960,720)})
        {
            window.Width=width;window.Height=height;
            await window.Dispatcher.InvokeAsync(window.UpdateLayout,DispatcherPriority.ApplicationIdle);
            var scroll=(ScrollViewer)window.Content;
            Check(scroll.ScrollableWidth<1,"no horizontal crop "+width);
            if(height<500)Check(scroll.ScrollableHeight>0,"short window scroll");
            if(width==360)Save(window,"narrow");
            start.BringIntoView();window.UpdateLayout();
            Check(start.IsEnabled&&start.IsVisible,"reconnect remains accessible");
        }
        await peer.Send(Logout);await Wait(()=>status.Text=="Pair in Spotify","session loss");
        Check(art.Source==null&&heading.Text.Length<160&&!shift.IsEnabled,"clears prior account");
        Invoke(start);await Wait(()=>status.Text=="Not connected","disconnect");
        Check(input.Text.Length==0&&start.Content.ToString()=="Connect","can reconnect");
        window.Close();
    }
    private static T Find<T>(DependencyObject node,string name) where T:FrameworkElement
    {
        static T? Next(DependencyObject o,string name)
        {
            if(o is T e&&AutomationProperties.GetAutomationId(e)==name)return e;
            for(int n=0;n<VisualTreeHelper.GetChildrenCount(o);++n)
                if (Next(VisualTreeHelper.GetChild(o,n),name) is {} found)return found;
            return null;
        }
        return Next(node,name)??throw new Exception("Missing actual control: "+name);
    }
    private static void Invoke(Button button)
    {
        var peer=new ButtonAutomationPeer(button);
        if(peer.GetPattern(PatternInterface.Invoke) is not IInvokeProvider invoker)throw new Exception("No invoke provider.");
        invoker.Invoke();
    }
    private static async Task Wait(Func<bool> predicate,string label)
    {
        long end=Environment.TickCount64+4000;
        while(!predicate()&&Environment.TickCount64<end)await Task.Delay(25);
        Check(predicate(),label);
    }
    private static ImageSource TestImage()
    {
        var drawing=new DrawingGroup();
        using(var dc=drawing.Open())
        {
            dc.DrawRectangle(new SolidColorBrush(Color.FromRgb(61,77,103)),null,new Rect(0,0,172,172));
            for(int i=0;i<7;i++)dc.DrawEllipse(null,new Pen(Brushes.Bisque,2),new Point(74,90),20+8*i,20+8*i);
        }
        var picture=new DrawingImage(drawing);picture.Freeze();return picture;
    }
    private static void Save(Window view,string name)
    {
        view.UpdateLayout();
        var frame=new RenderTargetBitmap((int)view.ActualWidth,(int)view.ActualHeight,96,96,PixelFormats.Pbgra32);
        frame.Render(view);
        var png=new PngBitmapEncoder();png.Frames.Add(BitmapFrame.Create(frame));
        Directory.CreateDirectory("receipts");
        using var outfile=File.Create(Path.Combine("receipts",name+".png"));png.Save(outfile);
        Check(outfile.Length>2000,"nonempty capture "+name);
    }
}
