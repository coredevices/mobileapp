"""Generates the unsigned Pebble Chat shortcut, which sends iMessages/SMS for the watch's Chat app.

    python3 make_pebble_chat.py unsigned.shortcut
    shortcuts sign --mode anyone --input unsigned.shortcut --output "Pebble Chat.shortcut"

Then share the signed shortcut to iCloud and put its link in CHAT_SHORTCUT_URL (ChatSetupDialog.kt).

Read results are lines of fields separated by SEP (lists of handles by PERSON_SEP/KIND_SEP). Fields the
app doesn't use are left empty, keeping their places:
  conversation: url|guid, (name), (preview), (last active), (read), (attributes), recipients (PERSON_SEP phones KIND_SEP emails)
  message: (guid), conversation url|guid, conversation name, author, "", body, date, (read), (service), recipients (if the task asks)
"""

import plistlib
import sys
import uuid

# Reported with every result. Raise it (and MIN_SHORTCUT_VERSION in IosChatPlatform.kt) when the app needs a newer shortcut.
SHORTCUT_VERSION = 4

OBJ_REPL = "\ufffc"
SEP = "\u001f"
PERSON_SEP = "\u001e"
KIND_SEP = "\u001d"

PEBBLE_APP = {
    "TeamIdentifier": "2KK9392YQN",
    "BundleIdentifier": "coredevices.coreapp",
    "Name": "Pebble",
    "ActionRequiresAppInstallation": True,
}


SMS_APP = {
    "TeamIdentifier": "0000000000",
    "BundleIdentifier": "com.apple.MobileSMS",
    "Name": "Messages",
    "ActionRequiresAppInstallation": True,
}


def uid():
    return str(uuid.uuid4()).upper()


def task_property(task_uuid, prop):
    return {
        "OutputUUID": task_uuid,
        "Type": "ActionOutput",
        "OutputName": "Pebble Chat Task",
        "Aggrandizements": [{
            "Type": "WFPropertyVariableAggrandizement",
            "PropertyName": prop,
            "PropertyUserInfo": {"WFLinkEntityContentPropertyUserInfoPropertyIdentifier": prop},
        }],
    }


def attachment(v):
    return {"Value": v, "WFSerializationType": "WFTextTokenAttachment"}


def link_prop(prop):
    return {
        "Type": "WFPropertyVariableAggrandizement",
        "PropertyName": prop,
        "PropertyUserInfo": {"WFLinkEntityContentPropertyUserInfoPropertyIdentifier": prop},
    }


def coerce(item_class):
    return {"Type": "WFCoercionVariableAggrandizement", "CoercionItemClass": item_class}


def output(output_uuid, name, props=(), iso_date=False, as_text=False):
    v = {"OutputUUID": output_uuid, "Type": "ActionOutput", "OutputName": name}
    aggs = [link_prop(p) if isinstance(p, str) else p for p in ([props] if isinstance(props, str) else props)]
    if iso_date:
        aggs.append({"Type": "WFDateFormatVariableAggrandizement", "WFDateFormatStyle": "ISO 8601", "WFISO8601IncludeTime": True})
    if as_text:
        aggs.append(coerce("WFStringContentItem"))
    if aggs:
        v["Aggrandizements"] = aggs
    return v


def item(repeat_uuid, props=(), iso_date=False, as_text=True):
    return output(repeat_uuid, "Repeat Item", props, iso_date=iso_date, as_text=as_text and not iso_date)


def text(parts):
    """A text with variables: literal strings and variable dicts."""
    string, attachments = "", {}
    for part in parts:
        if isinstance(part, str):
            string += part
        else:
            attachments[f"{{{len(string)}, 1}}"] = part
            string += OBJ_REPL
    return {"Value": {"string": string, "attachmentsByRange": attachments}, "WFSerializationType": "WFTextTokenString"}


def repeat(input_var, body):
    """Repeat with each; returns (start uuid, end uuid, actions). The end uuid's output is the list of results."""
    g, start, end = uid(), uid(), uid()
    return start, end, [
        {
            "WFWorkflowActionIdentifier": "is.workflow.actions.repeat.each",
            "WFWorkflowActionParameters": {"UUID": start, "GroupingIdentifier": g, "WFControlFlowMode": 0, "WFInput": attachment(input_var)},
        },
        *body(start),
        {
            "WFWorkflowActionIdentifier": "is.workflow.actions.repeat.each",
            "WFWorkflowActionParameters": {"UUID": end, "GroupingIdentifier": g, "WFControlFlowMode": 2},
        },
    ]


def gettext(parts):
    return {"WFWorkflowActionIdentifier": "is.workflow.actions.gettext", "WFWorkflowActionParameters": {"UUID": uid(), "WFTextActionText": text(parts)}}


def find(entity, sort_property, limit, templates):
    u = uid()
    params = {
        "UUID": u,
        "AppIntentDescriptor": dict(SMS_APP, AppIntentIdentifier=entity),
        "WFContentItemSortProperty": sort_property,
        "WFContentItemSortOrder": "Latest First",
        "WFContentItemLimitEnabled": True,
        "WFContentItemLimitNumber": attachment(limit),
        "WFContentItemFilter": {
            "Value": {
                "WFActionParameterFilterPrefix": 1,
                "WFActionParameterFilterTemplates": [dict(t, Removable=True) for t in templates],
                "WFContentPredicateBoundedDate": False,
            },
            "WFSerializationType": "WFContentPredicateTableTemplate",
        },
    }
    return u, {"WFWorkflowActionIdentifier": f"com.apple.MobileSMS.{entity}", "WFWorkflowActionParameters": params}


def set_variable(name, value):
    return {
        "WFWorkflowActionIdentifier": "is.workflow.actions.setvariable",
        "WFWorkflowActionParameters": {"WFInput": attachment(value), "WFVariableName": name},
    }


def recipient_actions(recipients):
    """One PERSON_SEP phones KIND_SEP emails per recipient; returns (end uuid, actions)."""
    # Contact coercion only on one conversation's recipients at a time: iOS stops sharing contacts past 20 items.
    def handles(r):
        def kind(name):
            return item(r, ["person", coerce("WFContactContentItem"), {"Type": "WFPropertyVariableAggrandizement", "PropertyName": name}])
        return [gettext([PERSON_SEP, kind("Phone Numbers"), KIND_SEP, kind("Email Addresses")])]

    _, end, actions = repeat(recipients, handles)
    return end, actions


# A read task's text when it needs no conversations (READ_MESSAGES_ONLY in IosChatPlatform.kt).
READ_MESSAGES_ONLY = "messages"


def read_actions(task_uuid):
    """The task's latest conversations (unless it says messages only) and messages, as lines (see the module docstring); the limits and filters come from the task (ChatShortcutTask)."""
    # Only filters on properties Spotlight indexes keep the query cheap; anything else loads every item.
    u_convs, find_convs = find("ConversationEntity", "dateLastActive", task_property(task_uuid, "conversationLimit"), [{
        "Operator": IS_IN_THE_LAST,
        "Values": {"Unit": DAYS, "Number": attachment(task_property(task_uuid, "conversationDays"))},
        "Property": "dateLastActive",
    }])

    def conversation(c):
        r_end, recipients = recipient_actions(item(c, "recipients", as_text=False))
        return [
            *recipients,
            gettext([
                item(c, [coerce("WFURLContentItem")]), "|", item(c, "conversationGUID"), SEP,
                SEP, SEP, SEP, SEP, SEP,
                output(r_end, "Repeat Results", as_text=True),
            ]),
        ]

    _, convs_end, convs = repeat(output(u_convs, "Conversation"), conversation)
    body_filter = task_property(task_uuid, "bodyFilter")
    message_limit = task_property(task_uuid, "messageLimit")
    before = {"Operator": IS_BEFORE, "Values": {"Date": attachment(task_property(task_uuid, "messagesBefore"))}, "Property": "date"}
    contains = {"Operator": CONTAINS, "Values": {"Unit": 4, "String": token(body_filter)}, "Property": "body"}
    u_filtered, find_filtered = find("MessageEntity", "date", message_limit, [contains, before])
    u_all, find_all = find("MessageEntity", "date", message_limit, [before])
    find_msgs = conditional(body_filter, HAS_ANY_VALUE,
                            [find_filtered, set_variable("Messages", output(u_filtered, "Messages"))],
                            [find_all, set_variable("Messages", output(u_all, "Messages"))])

    def message(m):
        r_end, recipients = recipient_actions(item(m, ["conversation", "recipients"], as_text=False))
        return [*conditional(task_property(task_uuid, "withRecipients"), GREATER_THAN, recipients, number=0), gettext([
            SEP,
            item(m, ["conversation", coerce("WFURLContentItem")]), "|", item(m, ["conversation", "conversationGUID"]), SEP,
            item(m, ["conversation", "displayName"]), SEP,
            item(m, "author"), SEP,
            "", SEP,
            item(m, "body"), SEP,
            item(m, "date", iso_date=True), SEP,
            SEP, SEP,
            output(r_end, "Repeat Results", as_text=True),
        ])]

    _, msgs_end, msgs = repeat({"Type": "Variable", "VariableName": "Messages"}, message)
    return [
        *conditional(task_property(task_uuid, "text"), IS_NOT, [find_convs, *convs], value=READ_MESSAGES_ONLY),
        *find_msgs, *msgs,
        report(task_uuid, output(convs_end, "Repeat Results"), output(msgs_end, "Repeat Results")),
    ]


def token(v):
    return {
        "Value": {"string": OBJ_REPL, "attachmentsByRange": {"{0, 1}": v}},
        "WFSerializationType": "WFTextTokenString",
    }


IS = 4
IS_NOT = 5
GREATER_THAN = 2
CONTAINS = 99
IS_BEFORE = 0
IS_IN_THE_LAST = 1001
DAYS = 16  # NSCalendarUnitDay
HAS_ANY_VALUE = 100


def conditional(v, condition, then, otherwise=None, value=None, number=None):
    """If [v condition value/number] then, else otherwise (no Otherwise branch when None)."""
    g = uid()
    params = {"GroupingIdentifier": g, "WFControlFlowMode": 0, "WFCondition": condition, "WFInput": {"Type": "Variable", "Variable": attachment(v)}}
    if value is not None:
        params["WFConditionalActionString"] = value
    if number is not None:
        params["WFNumberValue"] = number

    def mode(m):
        return {"WFWorkflowActionIdentifier": "is.workflow.actions.conditional", "WFWorkflowActionParameters": {"GroupingIdentifier": g, "WFControlFlowMode": m}}

    return [
        {"WFWorkflowActionIdentifier": "is.workflow.actions.conditional", "WFWorkflowActionParameters": params},
        *then,
        *([mode(1), *otherwise] if otherwise is not None else []),
        mode(2),
    ]


def report(task_uuid, conversations=None, messages=None):
    params = {
        "AppIntentDescriptor": dict(PEBBLE_APP, AppIntentIdentifier="ReportPebbleChatResultIntent"),
        "taskId": token(task_property(task_uuid, "taskId")),
        "success": True,
        "shortcutVersion": SHORTCUT_VERSION,
    }
    if conversations:
        params["conversations"] = attachment(conversations)
        params["messages"] = attachment(messages)
    return {"WFWorkflowActionIdentifier": "coredevices.coreapp.ReportPebbleChatResultIntent", "WFWorkflowActionParameters": params}


def build_shortcut():
    u_task = uid()
    op = task_property(u_task, "op")
    actions = [
        {
            "WFWorkflowActionIdentifier": "is.workflow.actions.comment",
            "WFWorkflowActionParameters": {
                "WFCommentActionText": f"Sends the messages you choose in the Chat app on your Pebble watch, and reads recent messages so you can reply to them. Version {SHORTCUT_VERSION}.",
            },
        },
        {
            "WFWorkflowActionIdentifier": "coredevices.coreapp.GetPebbleChatTaskIntent",
            "WFWorkflowActionParameters": {
                "UUID": u_task,
                "AppIntentDescriptor": dict(PEBBLE_APP, AppIntentIdentifier="GetPebbleChatTaskIntent"),
            },
        },
        *conditional(op, IS, [report(u_task)], value="ping"),
        *conditional(op, IS, [
            {
                "WFWorkflowActionIdentifier": "is.workflow.actions.sendmessage",
                "WFWorkflowActionParameters": {
                    "UUID": uid(),
                    "IntentAppDefinition": {
                        "BundleIdentifier": "com.apple.MobileSMS",
                        "Name": "Messages",
                        "TeamIdentifier": "0000000000",
                    },
                    "ShowWhenRun": False,
                    "WFSendMessageActionRecipients": attachment(task_property(u_task, "number")),
                    "WFSendMessageContent": token(task_property(u_task, "text")),
                },
            },
            report(u_task),
        ], value="send"),
        *conditional(op, IS, read_actions(u_task), value="read"),
    ]
    return {
        "WFWorkflowActions": actions,
        "WFWorkflowTriggers": [{
            "WFTriggerIdentifier": "WFNotificationTrigger",
            "WFTriggerUUID": uid(),
            "WFTriggerSerializedParameters": {
                "SelectedApps": [{
                    "BundleIdentifier": "coredevices.coreapp",
                    "Name": "Pebble",
                    "TeamIdentifier": "2KK9392YQN",
                }],
                "selectedBundleIdentifiers": ["coredevices.coreapp"],
            },
        }],
        "WFWorkflowClientVersion": "5114.0.8.3",
        "WFWorkflowHasOutputFallback": False,
        "WFWorkflowHasShortcutInputVariables": False,
        "WFWorkflowIcon": {
            "WFWorkflowIconGlyphNumber": 59414,
            "WFWorkflowIconStartColor": 4282601983,
        },
        "WFWorkflowImportQuestions": [],
        "WFWorkflowInputContentItemClasses": ["WFStringContentItem"],
        "WFWorkflowMinimumClientVersion": 900,
        "WFWorkflowMinimumClientVersionString": "900",
        "WFWorkflowOutputContentItemClasses": [],
        "WFWorkflowTypes": [],
        "WFQuickActionSurfaces": [],
    }


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "Pebble Chat.unsigned.shortcut"
    with open(out, "wb") as f:
        plistlib.dump(build_shortcut(), f, fmt=plistlib.FMT_BINARY)
    print(f"Wrote {out}")


if __name__ == "__main__":
    main()
