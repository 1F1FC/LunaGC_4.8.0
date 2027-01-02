-- Solo quest fixtures for missing 4.8 scene groups. Coordinates normally come
-- from the active guide. "at" borrows another guide for a hidden objective.
-- "to" uses a guide as an exit, "transfer" uses a ShareConfig transmit point.
-- Only the server's own current finish condition supplies a notification key.
local frog, star, scale, train = 70293185, 70293269, 70293233, 70711628
-- Visible props use the event gadgets. The worktop at their pivot has no
-- visible mesh. Standalone worktops have their own model and options.
local spring, pillar, brick, lantern = 70293370, 70293191, 70293218, 70293180
local squirrel, butterfly, book = 70293166, 70293171, 70711613
local clock, pipe, inspect = 70293343, 70293401, 70290406
-- Forest station, scene 100. The floating guide markers give us the horizontal
-- track axis. The train pivot is at station level, the controls are on deck.
-- Keep platform 105050 usable if the client has no walkable carriage.
local railY, deckY = 390.0, 392.6
-- The rail endpoint is the door-opening position. "to" identifies the next
-- quest guide only. A sea train must never transfer the rider to that guide.
-- Local offsets are relative to the lead car. Leave the ShareConfig seats
-- at z=-12.46 and z=-13.4 free for the other passengers.
local seat = { x=0, y=2.68, z=-10.5 }
local cityRail = "[100_0:-13.259,390.000,56.939,0,-7.17,0]"
local function forestTrain(step)
    step.group, step.model, step.modelAt = 610001105, train, 4016321
    step.headingFrom, step.headingTo = 4016320, 4016321
    step.modelY, step.parked, step.carriage = railY, true, 105001
    return step
end

-- The first three blows wind the spring. The final device depends on the puzzle.
local function windThen(action)
    local blow = { model=spring, option=1117, hit=true }
    return { blow, blow, blow, action }
end

-- Five points in crossing order. The active post also offers a pull option.
local starPath = {}
for i=0,4 do
    local angle = i * math.pi * 4 / 5
    starPath[i+1] = { model=pillar, device=70293190, option=324,
                      dx=math.sin(angle)*3, dz=math.cos(angle)*3 }
end
local rules = {
    -- The book is NPC 30557. Allow a return to the forest if the plot
    -- completed before the client could send QuestTransmitReq.
    [4016203] = { at=4016202, scene=3, transfer=4016202, model=book },
    [4016206] = { model=frog },
    [4016225] = { model=frog },
    [4016209] = { at=4016227, group=610003012, operator=pipe },
    [4016211] = { at=4016228, group=610003006, model=frog },
    [4016224] = { at=4016228, group=610003006, model=frog },
    [4016213] = { at=4016229, group=610002002, model=squirrel },
    [4016230] = { item=121007 },
    [4016231] = { item=121008 },
    [4016232] = { item=121009 },
    [4016234] = { group=610003070, model=70711641 },

    -- BV1jr421K71v 00:19–00:55 and BV1iw4m1k75y 09:22–10:27.
    [4016320] = forestTrain { floor=deckY, device=70293480, option=324,
                  platformPos="[100_910002014:32.826,390.270,-351.772]" },
    [4016322] = forestTrain { prop=true }, -- stay at the stop throughout the plot
    [4016321] = forestTrain { floor=deckY, platform=4016303, device=70293478,
                  conductor=30573, option=1337, depart=4016303 },
    [4016303] = forestTrain { option=77, to=4016304, rideSeconds=62, movingModel=70293195,
                  platformPos="[100_0:24.672,392.6,-338.584]",
                  seat=seat, railEnd=cityRail },
    [4016304] = { group=610001105, prop=true, model=train, modelPos=cityRail, carriage=105001 },
    [4016306] = { group=610001001, actions=windThen(
                  { model=pillar, device=70293190, option=324, dx=2.5, dz=2 }) },
    [4016330] = { prop=true, model=70293187 },
    [4016325] = { actions=windThen(
                  { model=70293340, option=1117, hit=true, dx=2.5 }) },
    [4016310] = { posts=true, actions=starPath },
    [4016312] = { model=star, option=1346 },
    [4016313] = { model=star, option=1346 },
    [4016314] = { model=star, option=1346 },
    [4016317] = { at=4016331, alternate=4016331, group=610001107, model=star, to=4016318 },

    -- BV1iw4m1k75y 55:48–59:42. Alight at the transfer station before
    -- clearing the second platform. 4016447 starts the following plot.
    [4016403] = { model=train, to=4016404, floor=deckY, modelY=railY, option=1337,
                  headingFrom=4016403, headingTo=4016404, carriage=93001,
                  platformPos="[100_910001061:512.041,390.176,256.030]",
                  rideSeconds=40, movingModel=70293195, seat=seat,
                  railEnd="[100_0:439.327,390.000,662.234]" },
    [4016405] = { group=610008027, battle=true, model=train, carriage=94001, modelAt=4016440, modelY=railY,
                  headingFrom=4016440, headingTo=4016447, device=70293480, option=324 },
    [4016440] = { model=train, to=4016447, floor=deckY, modelY=railY, option=1337,
                  headingFrom=4016440, headingTo=4016447, carriage=94001,
                  platformPos="[100_910001171:478.989,390.265,679.182]",
                  rideSeconds=21, movingModel=70293195, seat=seat,
                  railEnd="[100_910001155:620.729,390.000,702.303]" },
    [4016407] = { at=4016447, transfer=4016406, model=book },
    [4016408] = { model=scale },
    [4016411] = { model=scale, group=610008076 },
    [4016413] = { group=610008117, model=scale },
    [4016414] = { at=4016448, to=4016446, model=scale },
    [4016415] = { transfer=4016415, model=70293273 },
    -- Story domains have only scene metadata. Use the local quest's entry,
    -- dialogue and return coordinates as intermediate boarding points.
    [4016416] = { scene=20220, entry=1, dest="[20220_3:500.126,17.699,221.613,0.000,108.293,0.000]" },
    [4016442] = { scene=20220, pos="[20220_8:521.259,17.230,214.508]" },
    [4016418] = { scene=20220, pos="[20220_8:521.259,17.230,214.508]", transfer=4016417 },
    [4016452] = { transfer=4016418 },
    [4016443] = { scene=20221, entry=2, exit=3 },
    [4016444] = { scene=20221, entry=3, exit=5 },
    [4016445] = { scene=20221, entry=5, exit=6 },
    [4016421] = { scene=20221, entry=6, exit=7 },
    [4016428] = { scene=20221, entry=7, transfer=4016428, point=2 },
    [4016432] = { scene=20221, pos="[20221_3:8.452,7.469,409.094]", exit=7 },
    [4016454] = { scene=20221, entry=7, transfer=4016454 },
    [4016426] = { scene=20223, entry=8, transfer=4016425 },

    -- Hidden portions of world quests without a position in their own guide.
    [7906018] = { at=7906011 },
    [7906001] = { at=7906003 },
    [7906014] = { at=7906015, giving=7906001 },
    [7906019] = { at=7906015, giving=7906002 },
    [7906255] = { at=7906211 },
    [7906256] = { at=7906211 },
    [7906257] = { at=7906214 },
    [7906258] = { at=7906214 },
    [7906211] = { puzzle=true },
    [7906214] = { puzzle=true },
    [7906259] = { at=7906219 },
    [7906260] = { at=7906219 },
    [7906221] = { at=7906219 },
    [7906266] = { at=7906246 },
    [7906269] = { via=7906249 },
    [7906229] = { at=7906230 },
    [7906226] = { at=7906230 },
    [7906402] = { at=7906216 },
    [7906401] = { at=7906219 },
    [7906411] = { at=7906219 },
    [7906410] = { at=7906219 },
    [7906404] = { at=7906216 },
    [7906405] = { at=7906219 },
    [7906504] = { at=7906523, model=frog },
    [7906508] = { model=frog },
    [7906511] = { model=frog },
    [7906713] = { at=7906708 },
    [7906801] = { npc=7906802 },
    [7906802] = { npc=7906802, group=610001067 },
    [7906901] = { npc=7906902 },
    [7906903] = { npc=7906903 },
    [7907002] = { npc=7907001 },
    [7907502] = { npc=7907503 },
    [7907504] = { npc=7907504 },
    -- No world-space anchor was exported. The plot that enables this
    -- encounter is already spatially gated. Pin it once at the scene entrance.
    [7907802] = { group=610008016, localOrigin=true },
    [7908202] = { npc=7908201 },
}
-- Keep the destination and the interaction independent of the selected prop.
local function assign(ids, field, value)
    for _, id in ipairs(ids) do
        local rule = rules[id] or {}
        rule[field] = value
        rules[id] = rule
    end
end
for id = 7906249, 7906254 do rules[id] = { via=id } end
assign({4016416,4016442,4016418,4016452,4016443,4016444,4016445,4016421,
        4016428,4016432,4016454,4016426,7906003,7907802,7908202}, "model", brick)
assign({7906008,7906011,7906018,7906704,7906715,7906716,7906706,7906718,
        7906708,7906713,7906801,7906802}, "model", lantern)
assign({7906206,7906217,7906226,7906227,7906246,7906263,7907902}, "model", spring)
assign({7906211,7906214,7906219,7906255,7906256,7906257,7906258,7906259,7906260}, "model", pillar)
assign({7906204,7906205,7906216,7906221,7906224,7906229,7906249,7906250,7906251,
        7906252,7906253,7906254,7906266,7906269,7906402,7906405}, "operator", clock)
assign({7906001,7906014,7906019,7906239,7906245,7906264,7906265,7906401,7906404,
        7906410,7906411,7906901,7906903,7907002,7907502,7907504}, "operator", inspect)
assign({7906515,7906523}, "model", frog)
assign({7906603,7906606,7906609,7906610,7906611,7908104}, "model", squirrel)
assign({7906612}, "model", butterfly)
assign({7908102}, "operator", pipe)
rules[7906209] = { battle=true, operator=clock }
-- The hook is a player interaction point, not the pivot of the yellow car.
-- The rear mesh already sits behind the front mesh. Share their transform
-- on both the stationary and moving platforms. Keep the hook and seats fixed.
for _, step in pairs(rules) do
    if step.model == train then
        step.rearModel, step.rearZ = 70293196, 0
    end
end
fairy_quest_rules = rules
