INSTRUMENT {
    classvar <>instance;
    // the live mains (I8TMain), oldest first: see *all
    classvar mains;

    *initClass { mains = Array.new }

    *new {|server,createNew=false|
        instance = super.new.init(server,createNew);
        ^instance;
    }

    init {|server=nil,createNew=false|
		^I8TMain(server,createNew);
    }

    // Every live main, oldest first: made by INSTRUMENT(), INSTRUMENT(s, true) or I8TMain(...),
    // and not killed (i.kill) or freed (i.free) since, whatever its server's state. SYSTEM finds
    // the stale ones here after a crash (main.mixer.isStale); a main made while its server was
    // down has no mixer (nil). A new Array each time: changing it changes nothing here.
    *all { ^mains.copy }

    // the newest live main, or nil
    *current { ^mains.last }

    // I8TMain:init adds a main (twice == once: it keeps its place), I8TMain:kill / free remove
    // it. By identity: an I8TMain is an Event, and == compares what Events hold.
    *prAddMain {|main|
        if( mains.any {|m| m === main }.not ) { mains = mains.add(main) };
    }
    *prRemoveMain {|main|
        mains = mains.reject {|m| m === main };
    }

}
