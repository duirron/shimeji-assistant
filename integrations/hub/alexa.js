// The Alexa skill: "Alexa, pede pro assistente aizen abrir o acesso remoto em casa".
// The adapter checks Alexa's request signature and timestamp, and the skill ID.

const Alexa = require('ask-sdk-core');
const { ExpressAdapter } = require('ask-sdk-express-adapter');

/** The value of a slot, taking the synonym's canonical value (its id) when there is one. */
function slotId(input, name) {
  const slot = Alexa.getSlot(input.requestEnvelope, name);
  if (!slot) return null;
  const match = slot.resolutions?.resolutionsPerAuthority?.find((r) => r.status?.code === 'ER_SUCCESS_MATCH');
  return match ? match.values[0].value.id : slot.value || null;
}

function isIntent(input, ...names) {
  return Alexa.getRequestType(input.requestEnvelope) === 'IntentRequest'
    && names.includes(Alexa.getIntentName(input.requestEnvelope));
}

exports.handler = ({ skillId, defaultPeer, command, wake, serverStatus }) => {
  const LaunchHandler = {
    canHandle: (input) => Alexa.getRequestType(input.requestEnvelope) === 'LaunchRequest',
    handle: (input) => input.responseBuilder
      .speak('Oi! O que você quer que eu faça?')
      .reprompt('Por exemplo: abre o acesso remoto em casa, ou como está o servidor.')
      .getResponse(),
  };

  const CommandHandler = {
    canHandle: (input) => isIntent(input, 'ComandoIntent'),
    async handle(input) {
      const action = slotId(input, 'acao');
      const peer = (slotId(input, 'computador') || defaultPeer).toLowerCase();
      if (!action) {
        return input.responseBuilder.speak('Não entendi o que fazer.').reprompt('O que você quer que eu faça?').getResponse();
      }
      let reply;
      if (action === 'ligar') reply = await wake(peer, null);
      else if (action === 'servidor') reply = await serverStatus();
      else {
        reply = await command(peer, { acao: action, de: 'Alexa' }, 6500); // the Alexa waits 8 seconds at most
        if (reply === null) reply = `O computador ${peer} não respondeu. Deve estar desligado; peça para eu ligar ele.`;
      }
      return input.responseBuilder.speak(reply).getResponse();
    },
  };

  const HelpHandler = {
    canHandle: (input) => isIntent(input, 'AMAZON.HelpIntent'),
    handle: (input) => input.responseBuilder
      .speak('Diga, por exemplo: abre o acesso remoto em casa, liga o computador de casa, ou como está o servidor.')
      .reprompt('O que você quer que eu faça?')
      .getResponse(),
  };

  const StopHandler = {
    canHandle: (input) => isIntent(input, 'AMAZON.CancelIntent', 'AMAZON.StopIntent', 'AMAZON.FallbackIntent', 'AMAZON.NavigateHomeIntent'),
    handle: (input) => input.responseBuilder.speak('Tá bom.').getResponse(),
  };

  const SessionEndedHandler = {
    canHandle: (input) => Alexa.getRequestType(input.requestEnvelope) === 'SessionEndedRequest',
    handle: (input) => input.responseBuilder.getResponse(),
  };

  const ErrorHandler = {
    canHandle: () => true,
    handle(input, error) {
      console.error('Alexa skill error:', error);
      return input.responseBuilder.speak('Deu um erro aqui. Tente de novo.').getResponse();
    },
  };

  const skill = Alexa.SkillBuilders.custom()
    .withSkillId(skillId)
    .addRequestHandlers(LaunchHandler, CommandHandler, HelpHandler, StopHandler, SessionEndedHandler)
    .addErrorHandlers(ErrorHandler)
    .create();

  return new ExpressAdapter(skill, true, true).getRequestHandlers();
};
