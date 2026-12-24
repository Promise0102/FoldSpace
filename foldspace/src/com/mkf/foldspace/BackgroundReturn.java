package com.mkf.foldspace;

/** Places a hosted task behind existing tasks; never deletes an intermediate root with children. */
final class BackgroundReturn {
    interface Bridge {
        Object createRoot()throws Exception;
        void lowerRoot(Object root)throws Exception;
        void moveIntoRoot(Object root)throws Exception;
        void detachAtBottom()throws Exception;
        boolean commitAndConfirm()throws Exception;
        boolean empty(Object root)throws Exception;
        void delete(Object root)throws Exception;
    }
    static boolean restore(Bridge bridge)throws Exception{
        return HostNative.restoreBackground(bridge);
    }
    private BackgroundReturn(){}
}
