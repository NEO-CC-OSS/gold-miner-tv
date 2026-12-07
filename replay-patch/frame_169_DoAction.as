stop();
if(_root.gmReplayKey)
{
   Key.removeListener(_root.gmReplayKey);
}
_root.gmReplayKey = new Object();
_root.gmReplayKey.onKeyDown = function()
{
   if(_root._currentframe != 169)
   {
      Key.removeListener(this);
      return;
   }
   if(Key.getCode() == 40)
   {
      Key.removeListener(this);
      _root.gotoAndPlay(15);
      set("/:minerStrength",10);
      _root.total = 10;
      _root.time = 60;
      _root.goalAddOn = 0;
      _root.goal = 375;
      _root.level = 0;
      _root.stick = 0;
      _root.score = 0;
      _root.levelDis = 0;
   }
};
Key.addListener(_root.gmReplayKey);
