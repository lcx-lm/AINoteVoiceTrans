package com.classnote.app.capability;

public final class SummaryAngle {

    public static final String GENERAL = "general";
    public static final String CLASS_NOTES = "class_notes";
    public static final String FEYNMAN = "feynman";
    public static final String TOP_STUDENT = "top_student";
    public static final String[] STAGE_ORDER = {"上课中", "课后整理", "理解巩固", "考前复习"};

    public final String id;
    public final String name;
    public final String description;
    public final String[] tags;
    public final String stage;

    private SummaryAngle(String id, String name, String description, String[] tags, String stage) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.tags = tags;
        this.stage = stage;
    }

    public static final SummaryAngle[] PICKABLE = {
            new SummaryAngle(GENERAL, "智能总结",
                    "梳理知识框架、公式推导、考点易错与作业安排",
                    new String[]{"课程全景", "公式推导", "考点速查"}, "课后整理"),
            new SummaryAngle(CLASS_NOTES, "课堂笔记",
                    "按讲课顺序还原课堂主线、板书推导与例题",
                    new String[]{"讲课顺序", "板书例题", "康奈尔自测"}, "上课中"),
            new SummaryAngle(FEYNMAN, "费曼五步学习法",
                    "五步把概念讲成大白话，配生活类比与自测",
                    new String[]{"大白话", "生活类比", "五步自测"}, "理解巩固"),
            new SummaryAngle(TOP_STUDENT, "学霸笔记",
                    "先分科再匹配结构，沉淀题型方法与答题脉络",
                    new String[]{"分科模板", "题型方法", "主动回忆"}, "考前复习"),
    };

    public static SummaryAngle byId(String id) {
        if (id != null) {
            for (SummaryAngle angle : PICKABLE) {
                if (angle.id.equals(id.trim())) {
                    return angle;
                }
            }
        }
        return PICKABLE[0];
    }

    public static String nameOf(String id) {
        return byId(id).name;
    }
}
