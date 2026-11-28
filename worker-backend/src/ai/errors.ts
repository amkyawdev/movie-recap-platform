import { badRequest, forbidden, notFound } from '../security/validation';

export { forbidden, notFound };

export const validationError = (msg: string) => badRequest(msg);
