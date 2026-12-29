package com.mkf.foldspace;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public final class InputQueueTest {
    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void burst() {
        ArrayDeque<Runnable> work = new ArrayDeque<>();
        List<Integer> sent = new ArrayList<>();
        Set<Integer> recycled = new HashSet<>();
        InputQueue<Integer> q = new InputQueue<>(work::add, sent::add,
                e -> require(recycled.add(e), "double recycle " + e));
        q.offer(0,false);
        for (int i=1; i<=10000; i++) q.offer(i,true);
        q.offer(10001,false);
        require(work.size()==4, "drag backlog must be bounded");
        q.offer(10002,true);q.offer(10003,true);q.offer(10004,true);
        q.barrier();
        work.add(()->sent.add(-1));
        q.offer(10005,true);q.offer(10006,true);q.offer(10007,true);
        q.offer(10008,false);q.offer(10009,false);
        q.close();
        q.offer(10010,false);
        while(!work.isEmpty()) work.remove().run();
        require(sent.equals(Arrays.asList(0,1,10000,10001,10002,10004,-1,10005,10007,10008,10009)),
                "interleaved pointer/key sequence " + sent);
        require(recycled.size()==10011, "all events returned");
    }

    private static void inFlight() throws Exception {
        CountDownLatch entered=new CountDownLatch(1), resume=new CountDownLatch(1);
        List<Integer> sent=Collections.synchronizedList(new ArrayList<>());
        AtomicInteger recycled=new AtomicInteger();
        ExecutorService worker=Executors.newSingleThreadExecutor();
        InputQueue<Integer> q=new InputQueue<>(worker,e->{
            if(e==2){
                entered.countDown();
                try { resume.await(2,TimeUnit.SECONDS); }
                catch(InterruptedException ex) { throw new AssertionError(ex); }
            }
            sent.add(e);
        },e->recycled.incrementAndGet());
        try {
            q.offer(0,false); q.offer(1,true); q.offer(2,true);
            require(entered.await(2,TimeUnit.SECONDS),"worker did not start");
            for(int i=3;i<=5000;i++)q.offer(i,true);
            q.offer(5001,false);
        } finally { resume.countDown(); worker.shutdown(); }
        require(worker.awaitTermination(3,TimeUnit.SECONDS),"blocked worker");
        require(sent.equals(Arrays.asList(0,1,2,5000,5001)),"in-flight sample lost or replaced");
        require(recycled.get()==5002,"in-flight recycle count");
    }

    private static void gestures(){
        TouchStream stream=new TouchStream();
        require(!stream.accept(0,100,true,false,false),"input before ready");
        require(!stream.accept(0,100,false,true,true),"dangling up");
        require(stream.accept(1,200,true,false,true),"pad down");
        require(stream.superseded(1,210) && !stream.superseded(0,211) && !stream.superseded(1,150),
                "only a new contact on the same surface supersedes a missing up");
        require(!stream.accept(0,201,true,false,true),"simultaneous surface down");
        require(!stream.accept(1,100,false,true,true),"stale up");
        require(stream.accept(1,200,false,false,true),"pad move");
        require(stream.accept(1,200,false,true,true) && !stream.active(),"pad up");
        require(stream.accept(0,300,true,false,true),"texture down");
        stream.reset();
        require(!stream.accept(0,300,false,false,true),"tail after rotation");
        Object first=new Object(),second=new Object();
        require(HostSessionKey.owns(first,first) && !HostSessionKey.owns(first,second)
                && !HostSessionKey.owns(null,null),"stale display owner");
    }

    public static void main(String[] args)throws Exception {
        burst();inFlight();gestures();
        System.out.println("PASS: DOWN + 10000 pending MOVEs + UP use 4 FIFO tasks; pointer barriers, execution race and session ownership");
    }
}
